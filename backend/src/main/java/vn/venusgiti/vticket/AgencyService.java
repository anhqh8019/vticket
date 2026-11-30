package vn.venusgiti.vticket;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import jakarta.persistence.EntityManager;
import jakarta.validation.constraints.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import vn.venusgiti.vticket.Domain.*;
import vn.venusgiti.vticket.AgencyDomain.*;

@Service @Transactional
public class AgencyService {
 public record Create(@NotBlank @Size(max=150) String company,@NotBlank @Size(max=20) String phone,@NotBlank @Pattern(regexp="[A-Z0-9_-]+") @Size(max=40) String code,@NotNull Long productId,@Min(1) @Max(10000) int quantity,@NotNull LocalDate from,@NotNull LocalDate until,@NotNull @DecimalMin("1") @DecimalMax("999999999999999999") @Digits(integer=18,fraction=0) BigDecimal paidAmount,@NotBlank @Size(max=128) String paymentReference,@AssertTrue boolean paymentConfirmed){}
 public record IssueInput(@NotBlank @Pattern(regexp="[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String requestId,@Min(1) @Max(1000) int quantity,@Size(max=150) String guestName,@Size(max=500) String note){}
 public record View(String batchId,String code,String company,String phone,String productName,LocalDate from,LocalDate until,long quantity,long remaining,long issued,long used,BigDecimal paidAmount,String paymentReference,String status,String smileState,boolean active){}
 public record Issued(String accessToken,String bookingId,int quantity,boolean repeated){}
 public record History(String id,String batchId,String code,String company,int quantity,String guestName,String note,String createdBy,OffsetDateTime createdAt,String accessToken){}
 public record Report(List<View> lots,long periodTickets,long periodIssues,long totalIssues,int page,List<History> issues){}
 private final AgencyLots lots;private final AgencyIssues issues;private final TicketBatches batches;private final Bookings bookings;private final Products products;private final InventoryService inventory;private final Audits audits;private final Clock clock;private final JdbcTemplate db;private final EntityManager em;private final SmileProperties smile;
 AgencyService(AgencyLots l,AgencyIssues i,TicketBatches tb,Bookings b,Products p,InventoryService inv,Audits a,Clock c,JdbcTemplate db,EntityManager em,SmileProperties sm){lots=l;issues=i;batches=tb;bookings=b;products=p;inventory=inv;audits=a;clock=c;this.db=db;this.em=em;smile=sm;}
 private static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
 private LocalDate today(){return LocalDate.now(clock.withZone(ZONE));}
 private static void require(boolean ok,String text){BookingService.require(ok,text);}
 private static String clean(String s){return s==null?"":s.strip();}
 private static ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Không tìm thấy lô đại lý");}
 private void audit(String actor,String action,String target){var a=new Audit();a.actor=actor;a.action=action;a.target=target;a.happenedAt=clock.instant();audits.save(a);}
 private Booking booking(String name,String phone,String actor){var b=new Booking();b.id=UUID.randomUUID().toString();b.accessToken=UUID.randomUUID().toString();b.customerName=name;b.phone=phone;b.visitDate=today();b.channel=Channel.AGENCY;b.status=Status.PENDING;b.createdAt=clock.instant();b.expiresAt=b.createdAt.plusSeconds(900);b.soldBy=actor;b.subtotal=BigDecimal.ZERO;b.discount=BigDecimal.ZERO;b.total=BigDecimal.ZERO;return b;}
 public View create(Create in,String actor){
  require(in.paymentConfirmed()&&in.paidAmount()!=null&&in.paidAmount().signum()>0,"Admin phải xác nhận đại lý đã thanh toán trước");
  require(in.quantity()>0&&in.quantity()<=10000,"Mỗi lô từ 1 đến 10.000 vé");require(!in.until().isBefore(in.from())&&!in.until().isBefore(today()),"Thời hạn lô không hợp lệ");
  String phone=clean(in.phone()).replaceAll("[ ()-]","");require(phone.matches("\\+?[0-9]{8,15}"),"Số điện thoại đại lý không hợp lệ");require(!clean(in.company()).isEmpty()&&!clean(in.paymentReference()).isEmpty(),"Điền tên công ty và chứng từ thanh toán");
  inventory.lockProducts(List.of(in.productId()));var p=products.findById(in.productId()).orElseThrow();require(p.kind==Kind.TICKET&&p.active,"Chọn loại vé đang bán");
  require(!db.queryForObject("SELECT COUNT(*) FROM ticket_batches WHERE code=?",Long.class,in.code()).equals(1L),"Mã lô đã tồn tại");
  var paid=booking(clean(in.company()),phone,actor);paid.status=Status.PAID;paid.paidAt=clock.instant();paid.paymentMethod="AGENCY_PREPAID";paid.paymentReference=clean(in.paymentReference());paid.subtotal=in.paidAmount();paid.total=in.paidAmount();
  var line=new BookingLine();line.productId=p.id;line.name="Lô đại lý "+in.code();line.kind=Kind.SERVICE;line.quantity=1;line.ticketQuantity=0;line.unitPrice=in.paidAmount();line.includedServices=in.quantity()+" vé "+p.name;paid.lines.add(line);bookings.saveAndFlush(paid);
  var batch=inventory.createBatch(new Requests.BatchInput(in.code(),p.id,in.quantity(),in.from(),in.until()),actor);
  var lot=new Lot();lot.batchId=batch.id;lot.bookingId=paid.id;lot.company=clean(in.company());lot.phone=phone;lots.saveAndFlush(lot);audit(actor,"AGENCY_PREPAID_CREATED",batch.id);em.flush();return view(batch.id);
 }
 public Issued issue(String batchId,IssueInput in,String actor){
  require(in.quantity()>0&&in.quantity()<=1000,"Mỗi lần cấp từ 1 đến 1.000 vé");
  var found=lots.findById(batchId).orElseThrow(AgencyService::missing);var batch=batches.findById(batchId).orElseThrow(AgencyService::missing);inventory.lockProducts(List.of(batch.productId));var lot=lots.lockId(found.batchId).orElseThrow(AgencyService::missing);em.refresh(lot);em.refresh(batch);
  String guest=clean(in.guestName()).isEmpty()?lot.company:clean(in.guestName());String note=clean(in.note());
  var previous=issues.findById(in.requestId()).orElse(null);
  if(previous!=null){require(previous.batchId.equals(batchId)&&previous.quantity==in.quantity()&&previous.createdBy.equals(actor)&&previous.guestName.equals(guest)&&Objects.equals(previous.note,note),"Mã yêu cầu đã dùng cho lần cấp khác");var b=bookings.findById(previous.bookingId).orElseThrow();return new Issued(b.accessToken,b.id,previous.quantity,true);}
  var parent=bookings.findById(lot.bookingId).orElseThrow();require(parent.status==Status.PAID,"Lô đại lý chưa được xác nhận thanh toán");
  var p=products.findById(batch.productId).orElseThrow();require(p.kind==Kind.TICKET&&p.active,"Loại vé đang tạm dừng");
  var b=booking(guest,lot.phone,actor);var line=new BookingLine();line.productId=p.id;line.ticketProductId=p.id;line.ticketProductName=p.name;line.kind=Kind.TICKET;line.name=p.name;line.quantity=in.quantity();line.ticketQuantity=in.quantity();line.unitPrice=BigDecimal.ZERO;line.includedServices="Đại lý: "+lot.company+" · Lô: "+batch.code+(p.includedServiceIds.isEmpty()?"":" · "+p.includedServiceIds.stream().sorted().map(id->products.findById(id).orElseThrow().name).reduce((a,c)->a+", "+c).orElse(""));b.lines.add(line);
  inventory.reserveAgency(b,batchId);b=bookings.saveAndFlush(b);inventory.issue(b,clock.instant());b.status=Status.PAID;b.paidAt=clock.instant();b.paymentMethod="AGENCY_PASS";b.paymentReference=batchId;
  var issue=new Issue();issue.id=in.requestId();issue.batchId=batchId;issue.bookingId=b.id;issue.quantity=in.quantity();issue.guestName=guest;issue.note=note;issue.createdAt=clock.instant();issue.createdBy=actor;issues.saveAndFlush(issue);audit(actor,"AGENCY_TICKETS_ISSUED",b.id);return new Issued(b.accessToken,b.id,in.quantity(),false);
 }
 public View active(String id,boolean active,String actor){if(!lots.existsById(id))throw missing();inventory.active(id,active,actor);em.flush();return view(id);}
 @Transactional(readOnly=true) public List<View> list(){return views("");}
 @Transactional(readOnly=true) public View view(String id){return views(id).stream().findFirst().orElseThrow(AgencyService::missing);}
 private List<View> views(String id){
  String sql="""
   SELECT al.batch_id,al.company,al.phone,bt.code,bt.valid_from,bt.valid_until,bt.quantity,bt.active,bt.smile_sync_state,p.name,p.active AS product_active,b.total,b.payment_reference,b.status,
   SUM(CASE WHEN s.state='AVAILABLE' THEN 1 ELSE 0 END) AS remaining,
   SUM(CASE WHEN s.state IN ('SOLD','USED') THEN 1 ELSE 0 END) AS issued,
   SUM(CASE WHEN s.state='USED' THEN 1 ELSE 0 END) AS used
   FROM agency_lots al JOIN ticket_batches bt ON bt.id=al.batch_id JOIN products p ON p.id=bt.product_id JOIN bookings b ON b.id=al.booking_id LEFT JOIN ticket_stock s ON s.batch_id=bt.id
   """+(id.isEmpty()?"":" WHERE al.batch_id=?")+" GROUP BY al.batch_id,al.company,al.phone,bt.code,bt.valid_from,bt.valid_until,bt.quantity,bt.active,bt.smile_sync_state,p.name,p.active,b.total,b.payment_reference,b.status,bt.created_at ORDER BY bt.created_at DESC,bt.code";
  return db.query(sql,(rs,i)->{var from=rs.getObject("valid_from",LocalDate.class);var until=rs.getObject("valid_until",LocalDate.class);long remaining=rs.getLong("remaining");String status=!"PAID".equals(rs.getString("status"))?"UNPAID":until.isBefore(today())?"EXPIRED":from.isAfter(today())?"SCHEDULED":remaining==0?"EXHAUSTED":smile.enabled()&&!"SYNCED".equals(rs.getString("smile_sync_state"))?"WAITING_SMILE":!rs.getBoolean("active")||!rs.getBoolean("product_active")?"PAUSED":"ACTIVE";return new View(rs.getString("batch_id"),rs.getString("code"),rs.getString("company"),rs.getString("phone"),rs.getString("name"),from,until,rs.getLong("quantity"),remaining,rs.getLong("issued"),rs.getLong("used"),rs.getBigDecimal("total"),rs.getString("payment_reference"),status,rs.getString("smile_sync_state"),rs.getBoolean("active"));},id.isEmpty()?new Object[]{}:new Object[]{id});
 }
 private record Query(String where,List<Object> args){}
 private Query period(LocalDate from,LocalDate to,String batchId){require(!from.isAfter(to)&&ChronoUnit.DAYS.between(from,to)<=366,"Chọn kỳ báo cáo tối đa 367 ngày");require(batchId.length()<=36,"Mã lô không hợp lệ");var args=new ArrayList<Object>();args.add(from.atStartOfDay(ZONE).toOffsetDateTime());args.add(to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime());String where=" WHERE ai.created_at>=? AND ai.created_at<?";if(!batchId.isEmpty()){where+=" AND ai.batch_id=?";args.add(batchId);}return new Query(where,args);}
 @Transactional(readOnly=true) public Report report(LocalDate from,LocalDate to,String batchId,int page){
  require(page>=0&&page<=1000000,"Trang không hợp lệ");var q=period(from,to,batchId);
  long total=db.queryForObject("SELECT COUNT(*) FROM agency_issues ai"+q.where,Long.class,q.args.toArray());long quantity=db.queryForObject("SELECT COALESCE(SUM(ai.quantity),0) FROM agency_issues ai"+q.where,Long.class,q.args.toArray());
  var args=new ArrayList<>(q.args);args.add(page*100);args.add(100);
  var rows=db.query("SELECT ai.id,ai.batch_id,bt.code,al.company,ai.quantity,ai.guest_name,ai.note,ai.created_by,ai.created_at,b.access_token FROM agency_issues ai JOIN agency_lots al ON al.batch_id=ai.batch_id JOIN ticket_batches bt ON bt.id=ai.batch_id JOIN bookings b ON b.id=ai.booking_id"+q.where+" ORDER BY ai.created_at DESC,ai.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",(rs,i)->new History(rs.getString("id"),rs.getString("batch_id"),rs.getString("code"),rs.getString("company"),rs.getInt("quantity"),rs.getString("guest_name"),rs.getString("note"),rs.getString("created_by"),rs.getObject("created_at",OffsetDateTime.class),rs.getString("access_token")),args.toArray());
  return new Report(views(batchId),quantity,total,total,page,rows);
 }
 @Transactional(readOnly=true) public String csv(LocalDate from,LocalDate to,String batchId){
  var csv=new StringBuilder("\uFEFFBáo cáo đại lý,").append(from).append(',').append(to).append("\r\nLô,Công ty,Điện thoại,Loại vé,Tổng vé,Đã cấp,Còn lại,Hết hạn,Trạng thái\r\n");
  for(var v:views(batchId))csv.append(cell(v.code)).append(',').append(cell(v.company)).append(',').append(cell(v.phone)).append(',').append(cell(v.productName)).append(',').append(v.quantity).append(',').append(v.issued).append(',').append(v.remaining).append(',').append(v.until).append(',').append(cell(v.status)).append("\r\n");
  var q=period(from,to,batchId);csv.append("\r\nNgày cấp giờ Việt Nam,Lô,Công ty,Số vé,Khách/đoàn,Lễ tân,Ghi chú\r\n");db.query("SELECT ai.created_at,bt.code,al.company,ai.quantity,ai.guest_name,ai.created_by,ai.note FROM agency_issues ai JOIN agency_lots al ON al.batch_id=ai.batch_id JOIN ticket_batches bt ON bt.id=ai.batch_id"+q.where+" ORDER BY ai.created_at DESC,ai.id",(org.springframework.jdbc.core.RowCallbackHandler)rs->{csv.append(cell(rs.getObject("created_at",OffsetDateTime.class).atZoneSameInstant(ZONE).toOffsetDateTime().toString())).append(',').append(cell(rs.getString("code"))).append(',').append(cell(rs.getString("company"))).append(',').append(rs.getInt("quantity")).append(',').append(cell(rs.getString("guest_name"))).append(',').append(cell(rs.getString("created_by"))).append(',').append(cell(rs.getString("note"))).append("\r\n");},q.args.toArray());return csv.toString();
 }
 private static String cell(String text){return BusinessReportController.cell(clean(text).isEmpty()?"—":text);}
}
