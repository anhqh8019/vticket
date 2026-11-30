package vn.venusgiti.vticket;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/reports/batches")
@Transactional(readOnly=true)
public class BatchReportController {
 private final JdbcTemplate db;
 public BatchReportController(JdbcTemplate db){this.db=db;}
 private static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
 public record Filter(LocalDate from,LocalDate to,String channel,String seller,String voucher,String batchId,boolean allHistory){
  public Filter(LocalDate from,LocalDate to,String channel,String seller,String voucher,String batchId){this(from,to,channel,seller,voucher,batchId,false);}
 }
 public record Batch(String id,String code,String productName,LocalDate validFrom,LocalDate validUntil,boolean active,long total,long available,long reserved,long issued,long used,long periodTickets,long periodOrders,long comboTickets,long voucherTickets,long monthlyTickets,long unknownTickets){}
 public record Group(String batchId,String batchCode,String origin,String attribution,String voucher,int discountPercent,String channel,long tickets,long orders){}
 public record Combo(long id,String code,String name,boolean active){}
 public record Detail(String ticketCode,String serial,String barcode,String orderId,OffsetDateTime paidAt,LocalDate visitDate,String origin,String attribution,String voucher,int discountPercent,String channel,String seller,boolean child,OffsetDateTime checkedInAt,OffsetDateTime soldAt,String orderStatus,boolean hasTicket){}
 public record Report(Filter filter,List<Batch> batches,List<Group> groups){}
 public record Page(Filter filter,String batchCode,List<Combo> configuredCombos,long total,int page,List<Detail> tickets,long issuedInBatch,long missingTicketRecords){}
 private static String text(String s){return s==null?"":s;}
 private record Query(String cte,List<Object> args){}
 private Query query(Filter f){
  if(!f.allHistory&&(f.from.isAfter(f.to)||ChronoUnit.DAYS.between(f.from,f.to)>366))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Chọn kỳ tối đa 367 ngày, ngày bắt đầu không sau ngày kết thúc");
  if(!f.channel.isEmpty()&&!Set.of("ONLINE","COUNTER","AGENCY").contains(f.channel))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Kênh bán không hợp lệ");
  if(f.seller.length()>100||f.voucher.length()>64||f.batchId.length()>36)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Bộ lọc quá dài");
  var args=new ArrayList<Object>();
  if(f.allHistory&&f.batchId.isEmpty())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Chọn một lô để xem toàn bộ lịch sử");
  String where;
  if(f.allHistory){where=" WHERE s.state IN ('SOLD','USED')";}
  else {where=" WHERE b.status='PAID' AND b.paid_at>=? AND b.paid_at<?";args.add(f.from.atStartOfDay(ZONE).toOffsetDateTime());args.add(f.to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime());}
  if(!f.channel.isEmpty()){where+=" AND b.channel=?";args.add(f.channel);}
  if(!f.seller.isBlank()){where+=" AND b.sold_by=?";args.add(f.seller.strip());}
  if(!f.voucher.isBlank()){where+=" AND b.voucher_code=?";args.add(f.voucher.strip());}
  if(!f.batchId.isEmpty()){where+=" AND bt.id=?";args.add(f.batchId);}
  String cte="""
   WITH candidates AS (
    SELECT booking_id,COALESCE(ticket_product_id,product_id) AS product_id,child,MIN(id) AS line_id,COUNT(*) AS matches
    FROM booking_lines WHERE kind IN ('TICKET','COMBO')
    GROUP BY booking_id,COALESCE(ticket_product_id,product_id),child
   ), facts AS (
    SELECT bt.id AS batch_id,bt.code AS batch_code,COALESCE(t.ticket_code,s.code) AS ticket_code,COALESCE(t.smile_serial,s.smile_serial) AS smile_serial,COALESCE(t.smile_barcode,s.smile_barcode) AS smile_barcode,COALESCE(b.id,s.sold_order_id) AS order_id,b.paid_at,COALESCE(t.visit_date,b.visit_date) AS visit_date,
     s.sold_at,b.status AS order_status,CASE WHEN t.id IS NULL THEN 0 ELSE 1 END AS has_ticket,
     CASE WHEN t.id IS NULL THEN N'Thiếu bản ghi vé' WHEN b.payment_method='AGENCY_PASS' THEN N'Đại lý trả trước' WHEN b.payment_method='MONTHLY_PASS' THEN N'Thẻ tháng'
      WHEN l.kind='COMBO' THEN CONCAT('Combo: ',l.name,' [#',CAST(l.product_id AS VARCHAR(30)),']') WHEN l.kind='TICKET' THEN CONCAT(N'Vé lẻ: ',l.name,' [#',CAST(l.product_id AS VARCHAR(30)),']') ELSE N'Chưa xác định dòng bán' END AS origin,
     CASE WHEN t.id IS NULL THEN 'MISSING_TICKET' WHEN b.payment_method='AGENCY_PASS' THEN 'AGENCY_PASS' WHEN b.payment_method='MONTHLY_PASS' THEN 'MONTHLY_PASS' WHEN l.id IS NULL THEN 'UNKNOWN' WHEN t.booking_line_id IS NOT NULL THEN 'EXACT' ELSE 'LEGACY_SINGLE' END AS attribution,
     CASE WHEN l.kind='COMBO' AND (b.payment_method IS NULL OR b.payment_method<>'MONTHLY_PASS') THEN 1 ELSE 0 END AS is_combo,
     CASE WHEN b.payment_method='MONTHLY_PASS' THEN 1 ELSE 0 END AS is_monthly,
     COALESCE(b.voucher_code,'') AS voucher,b.discount_percent,b.channel,COALESCE(b.sold_by,'') AS seller,t.child,t.checked_in_at
    FROM tickets t JOIN ticket_stock s ON s.id=t.stock_id JOIN ticket_batches bt ON bt.id=s.batch_id JOIN bookings b ON b.id=t.booking_id
    LEFT JOIN candidates c ON c.booking_id=b.id AND c.product_id=s.product_id AND c.child=t.child AND c.matches=1
    LEFT JOIN booking_lines l ON l.id=COALESCE(t.booking_line_id,c.line_id) AND l.booking_id=b.id
   """+where+" ) ";
  if(f.allHistory)cte=cte.replace(
   "FROM tickets t JOIN ticket_stock s ON s.id=t.stock_id JOIN ticket_batches bt ON bt.id=s.batch_id JOIN bookings b ON b.id=t.booking_id",
   "FROM ticket_stock s JOIN ticket_batches bt ON bt.id=s.batch_id LEFT JOIN tickets t ON t.stock_id=s.id LEFT JOIN bookings b ON b.id=COALESCE(t.booking_id,s.sold_order_id)");
  return new Query(cte,args);
 }
 @GetMapping
 public Report report(@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="") String channel,@RequestParam(defaultValue="") String seller,@RequestParam(defaultValue="") String voucher,@RequestParam(defaultValue="") String batchId){
  var f=new Filter(from,to,channel,seller,voucher,batchId);var q=query(f);
  var stats=db.query(q.cte+"SELECT batch_id,COUNT(*) AS tickets,COUNT(DISTINCT order_id) AS orders,SUM(is_combo) AS combo,SUM(is_monthly) AS monthly,SUM(CASE WHEN voucher<>'' THEN 1 ELSE 0 END) AS vouchers,SUM(CASE WHEN attribution='UNKNOWN' THEN 1 ELSE 0 END) AS unknown_count FROM facts GROUP BY batch_id",(rs,i)->Map.entry(rs.getString("batch_id"),new long[]{rs.getLong("tickets"),rs.getLong("orders"),rs.getLong("combo"),rs.getLong("monthly"),rs.getLong("vouchers"),rs.getLong("unknown_count")}),q.args.toArray());
  var counts=new HashMap<String,long[]>();stats.forEach(e->counts.put(e.getKey(),e.getValue()));
  var invArgs=new ArrayList<Object>();String inventoryWhere="";if(!batchId.isEmpty()){inventoryWhere=" WHERE bt.id=?";invArgs.add(batchId);}
  var batches=db.query("""
   SELECT bt.id,bt.code,p.name,bt.valid_from,bt.valid_until,bt.active,COUNT(s.id) AS total,
    SUM(CASE WHEN s.state='AVAILABLE' THEN 1 ELSE 0 END) AS available,
    SUM(CASE WHEN s.state='RESERVED' THEN 1 ELSE 0 END) AS reserved,
    SUM(CASE WHEN s.state IN ('SOLD','USED') THEN 1 ELSE 0 END) AS issued,
    SUM(CASE WHEN s.state='USED' THEN 1 ELSE 0 END) AS used
   FROM ticket_batches bt JOIN products p ON p.id=bt.product_id LEFT JOIN ticket_stock s ON s.batch_id=bt.id
   """+inventoryWhere+" GROUP BY bt.id,bt.code,p.name,bt.valid_from,bt.valid_until,bt.active,bt.created_at ORDER BY bt.created_at DESC,bt.id",(rs,i)->{var a=counts.getOrDefault(rs.getString("id"),new long[6]);return new Batch(rs.getString("id"),rs.getString("code"),rs.getString("name"),rs.getObject("valid_from",LocalDate.class),rs.getObject("valid_until",LocalDate.class),rs.getBoolean("active"),rs.getLong("total"),rs.getLong("available"),rs.getLong("reserved"),rs.getLong("issued"),rs.getLong("used"),a[0],a[1],a[2],a[4],a[3],a[5]);},invArgs.toArray());
  var groups=db.query(q.cte+"SELECT batch_id,batch_code,origin,attribution,voucher,discount_percent,channel,COUNT(*) AS tickets,COUNT(DISTINCT order_id) AS orders FROM facts GROUP BY batch_id,batch_code,origin,attribution,voucher,discount_percent,channel ORDER BY batch_code,origin,voucher,channel",(rs,i)->new Group(rs.getString("batch_id"),rs.getString("batch_code"),rs.getString("origin"),rs.getString("attribution"),rs.getString("voucher"),rs.getInt("discount_percent"),rs.getString("channel"),rs.getLong("tickets"),rs.getLong("orders")),q.args.toArray());
  return new Report(f,batches,groups);
 }
 @GetMapping("/{id}/tickets")
 public Page tickets(@PathVariable String id,@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="") String channel,@RequestParam(defaultValue="") String seller,@RequestParam(defaultValue="") String voucher,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="false") boolean allHistory){
  if(page<0||page>1000000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Trang không hợp lệ");
  var f=allHistory?new Filter(from,to,"","","",id,true):new Filter(from,to,channel,seller,voucher,id);var q=query(f);
  var codes=db.query("SELECT code FROM ticket_batches WHERE id=?",(rs,i)->rs.getString(1),id);if(codes.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Không tìm thấy lô vé");
  var combos=db.query("SELECT p.id,p.code,p.name,p.active FROM products p JOIN ticket_batches bt ON bt.product_id=p.combo_ticket_id WHERE bt.id=? AND p.kind='COMBO' ORDER BY p.code",(rs,i)->new Combo(rs.getLong("id"),rs.getString("code"),rs.getString("name"),rs.getBoolean("active")),id);
  long total=db.queryForObject(q.cte+"SELECT COUNT(*) FROM facts",Long.class,q.args.toArray());
  var args=new ArrayList<>(q.args);args.add(page*100);args.add(100);
  var rows=db.query(q.cte+"SELECT * FROM facts ORDER BY paid_at DESC,order_id,ticket_code OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",(rs,i)->new Detail(rs.getString("ticket_code"),text(rs.getString("smile_serial")),text(rs.getString("smile_barcode")),rs.getString("order_id"),rs.getObject("paid_at",OffsetDateTime.class),rs.getObject("visit_date",LocalDate.class),rs.getString("origin"),rs.getString("attribution"),rs.getString("voucher"),rs.getInt("discount_percent"),rs.getString("channel"),rs.getString("seller"),rs.getBoolean("child"),rs.getObject("checked_in_at",OffsetDateTime.class),rs.getObject("sold_at",OffsetDateTime.class),text(rs.getString("order_status")),rs.getBoolean("has_ticket")),args.toArray());
  long issued=db.queryForObject("SELECT COUNT(*) FROM ticket_stock WHERE batch_id=? AND state IN ('SOLD','USED')",Long.class,id);
  long missing=db.queryForObject("SELECT COUNT(*) FROM ticket_stock s LEFT JOIN tickets t ON t.stock_id=s.id WHERE s.batch_id=? AND s.state IN ('SOLD','USED') AND t.id IS NULL",Long.class,id);
  return new Page(f,codes.getFirst(),combos,total,page,rows,issued,missing);
 }
 public Page tickets(String id,LocalDate from,LocalDate to,String channel,String seller,String voucher,int page){return tickets(id,from,to,channel,seller,voucher,page,false);}
 @GetMapping(value="/export",produces="text/csv;charset=UTF-8")
 public ResponseEntity<String> export(@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="") String channel,@RequestParam(defaultValue="") String seller,@RequestParam(defaultValue="") String voucher,@RequestParam(defaultValue="") String batchId){
  var r=report(from,to,channel,seller,voucher,batchId);var csv=new StringBuilder("\uFEFFBáo cáo lô vé,").append(from).append(',').append(to).append("\r\nKênh,").append(cell(channel)).append(",Tài khoản,").append(cell(seller)).append(",Voucher,").append(cell(voucher)).append("\r\n");
  csv.append("Lô,Loại vé,Tổng kho hiện tại,Còn kho,Đang giữ,Đã xuất toàn bộ,Đã dùng VTicket,Đã xuất trong kỳ,Số đơn trong kỳ,Qua combo,Dùng voucher,Cấp từ thẻ tháng,Chưa rõ dòng bán\r\n");
  for(var b:r.batches)csv.append(cell(b.code)).append(',').append(cell(b.productName)).append(',').append(b.total).append(',').append(b.available).append(',').append(b.reserved).append(',').append(b.issued).append(',').append(b.used).append(',').append(b.periodTickets).append(',').append(b.periodOrders).append(',').append(b.comboTickets).append(',').append(b.voucherTickets).append(',').append(b.monthlyTickets).append(',').append(b.unknownTickets).append("\r\n");
  csv.append("\r\nLô,Nguồn bán,Cách xác định,Voucher,Giảm phần trăm,Kênh,Số vé,Số đơn\r\n");
  for(var g:r.groups)csv.append(cell(g.batchCode)).append(',').append(cell(g.origin)).append(',').append(cell(g.attribution)).append(',').append(cell(g.voucher)).append(',').append(g.discountPercent).append(',').append(cell(g.channel)).append(',').append(g.tickets).append(',').append(g.orders).append("\r\n");
  return ResponseEntity.ok().header("Cache-Control","no-store").header("Content-Disposition","attachment; filename=batch-report-"+from+"-"+to+".csv").body(csv.toString());
 }
 @GetMapping(value="/{id}/tickets/export",produces="text/csv;charset=UTF-8")
 public ResponseEntity<String> exportTickets(@PathVariable String id,@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="") String channel,@RequestParam(defaultValue="") String seller,@RequestParam(defaultValue="") String voucher,@RequestParam(defaultValue="false") boolean allHistory){
  var f=allHistory?new Filter(from,to,"","","",id,true):new Filter(from,to,channel,seller,voucher,id);var q=query(f);
  if(db.queryForObject("SELECT COUNT(*) FROM ticket_batches WHERE id=?",Long.class,id)==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Không tìm thấy lô vé");
  var csv=new StringBuilder("\uFEFFChi tiết vé theo lô,").append(allHistory?"Toàn bộ lịch sử":from).append(',').append(allHistory?"Không áp bộ lọc kỳ/kênh/nhân viên/voucher":to).append("\r\nKênh,").append(cell(f.channel)).append(",Tài khoản,").append(cell(f.seller)).append(",Voucher,").append(cell(f.voucher)).append("\r\nLô,Mã vé,Seri,Barcode,Đơn,Thanh toán giờ Việt Nam,Ngày dùng,Nguồn bán,Cách xác định,Voucher,Giảm phần trăm,Kênh,Tài khoản,Trẻ em,Check-in VTicket giờ Việt Nam,Xuất kho giờ Việt Nam,Trạng thái đơn,Có bản ghi vé\r\n");
  db.query(q.cte+"SELECT * FROM facts ORDER BY paid_at DESC,order_id,ticket_code",(org.springframework.jdbc.core.RowCallbackHandler)rs->{
   for(String column:List.of("batch_code","ticket_code","smile_serial","smile_barcode","order_id"))csv.append(cell(rs.getString(column))).append(',');
   csv.append(cell(localTime(rs.getObject("paid_at",OffsetDateTime.class)))).append(',').append(cell(rs.getObject("visit_date",LocalDate.class)==null?"":rs.getObject("visit_date",LocalDate.class).toString())).append(',');
   for(String column:List.of("origin","attribution","voucher"))csv.append(cell(rs.getString(column))).append(',');
   csv.append(rs.getInt("discount_percent")).append(',').append(cell(rs.getString("channel"))).append(',').append(cell(rs.getString("seller"))).append(',').append(!rs.getBoolean("has_ticket")?"Không xác định":rs.getBoolean("child")?"Có":"Không").append(',');
   var checked=rs.getObject("checked_in_at",OffsetDateTime.class);csv.append(cell(checked==null?"":checked.atZoneSameInstant(ZONE).toOffsetDateTime().toString())).append(',').append(cell(localTime(rs.getObject("sold_at",OffsetDateTime.class)))).append(',').append(cell(rs.getString("order_status"))).append(',').append(rs.getBoolean("has_ticket")?"Có":"Không").append("\r\n");
  },q.args.toArray());
  return ResponseEntity.ok().header("Cache-Control","no-store").header("Content-Disposition","attachment; filename=batch-tickets-"+id+".csv").body(csv.toString());
 }
 public ResponseEntity<String> exportTickets(String id,LocalDate from,LocalDate to,String channel,String seller,String voucher){return exportTickets(id,from,to,channel,seller,voucher,false);}
 private static String localTime(OffsetDateTime time){return time==null?"":time.atZoneSameInstant(ZONE).toOffsetDateTime().toString();}
 private static String cell(String s){return BusinessReportController.cell(s==null||s.isEmpty()?"—":s);}
}
