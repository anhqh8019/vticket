package vn.venusgiti.vticket;

import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/reports/business")
public class BusinessReportController {
 private final JdbcTemplate db;
 private static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
 public BusinessReportController(JdbcTemplate db){this.db=db;}
 public record Totals(long orders,BigDecimal gross,BigDecimal discount,BigDecimal revenue,long monthlyCards,long monthlyVisits) {}
 public record Row(String name,long orders,long quantity,BigDecimal gross,BigDecimal discount,BigDecimal revenue) {}
 public record Report(LocalDate from,LocalDate to,String channel,String seller,Totals totals,List<Row> daily,List<Row> products,List<Row> channels,List<Row> payments,List<Row> sellers) {}
 private static class Sum {
  Set<String> orders=new HashSet<>();long quantity;BigDecimal gross=BigDecimal.ZERO,discount=BigDecimal.ZERO,revenue=BigDecimal.ZERO;
  void add(String id,long q,BigDecimal g,BigDecimal d,BigDecimal n){orders.add(id);quantity+=q;gross=gross.add(g);discount=discount.add(d);revenue=revenue.add(n);}
  Row row(String name){return new Row(name,orders.size(),quantity,gross,discount,revenue);}
 }
 private record Sale(String id,LocalDate day,String channel,String payment,String seller,String tier,BigDecimal gross,BigDecimal discount,BigDecimal net) {}
 private record Line(String order,long product,String name,String kind,boolean child,int quantity,BigDecimal amount) {}
 private static String value(String s){return s==null||s.isBlank()?"Không xác định":s;}
 private static void add(Map<String,Sum> m,String key,String id,long q,BigDecimal g,BigDecimal d,BigDecimal n){m.computeIfAbsent(key,k->new Sum()).add(id,q,g,d,n);}
 private static List<Row> rows(Map<String,Sum> m){return m.entrySet().stream().map(e->e.getValue().row(e.getKey())).toList();}
 @GetMapping @Transactional(readOnly=true)
 public Report report(@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="") String channel,@RequestParam(defaultValue="") String seller){
  if(from.isAfter(to)||ChronoUnit.DAYS.between(from,to)>366)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Chọn khoảng thời gian tối đa 367 ngày, ngày bắt đầu không sau ngày kết thúc");
  if(!channel.isEmpty()&&!Set.of("ONLINE","COUNTER","AGENCY").contains(channel))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Kênh bán không hợp lệ");
  if(seller.length()>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Tên nhân viên quá dài");
  var start=from.atStartOfDay(ZONE).toOffsetDateTime();var end=to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime();
  String where=" WHERE b.status='PAID' AND b.paid_at>=? AND b.paid_at<?";
  var args=new ArrayList<Object>(List.of(start,end));
  if(!channel.isEmpty()){where+=" AND b.channel=?";args.add(channel);}
  if(!seller.isBlank()){where+=" AND b.sold_by=?";args.add(seller.strip());}
  // Include daily monthly-pass issuances separately; their zero-value orders are not sales.
  var sales=db.query("SELECT b.id,b.paid_at,b.channel,b.payment_method,b.sold_by,b.subtotal,b.discount,b.total,p.tier FROM bookings b LEFT JOIN monthly_passes p ON p.booking_id=b.id"+where+" AND (b.payment_method IS NULL OR b.payment_method NOT IN ('MONTHLY_PASS','AGENCY_PASS')) ORDER BY b.paid_at,b.id",(rs,i)->new Sale(rs.getString("id"),rs.getObject("paid_at",OffsetDateTime.class).atZoneSameInstant(ZONE).toLocalDate(),value(rs.getString("channel")),value(rs.getString("payment_method")),value(rs.getString("sold_by")),rs.getString("tier"),rs.getBigDecimal("subtotal"),rs.getBigDecimal("discount"),rs.getBigDecimal("total")),args.toArray());
  long visits=db.queryForObject("SELECT COUNT(*) FROM bookings b"+where+" AND b.payment_method='MONTHLY_PASS'",Long.class,args.toArray());
  var lines=db.query("SELECT l.booking_id,l.product_id,l.name,l.kind,l.child,l.quantity,l.unit_price FROM booking_lines l JOIN bookings b ON b.id=l.booking_id"+where+" AND (b.payment_method IS NULL OR b.payment_method NOT IN ('MONTHLY_PASS','AGENCY_PASS')) ORDER BY l.booking_id,l.id",(rs,i)->new Line(rs.getString("booking_id"),rs.getLong("product_id"),rs.getString("name"),rs.getString("kind"),rs.getBoolean("child"),rs.getInt("quantity"),rs.getBigDecimal("unit_price").multiply(BigDecimal.valueOf(rs.getInt("quantity")))),args.toArray());
  var byOrder=new HashMap<String,List<Line>>();for(var l:lines)byOrder.computeIfAbsent(l.order,k->new ArrayList<>()).add(l);
  var daily=new TreeMap<String,Sum>();var products=new TreeMap<String,Sum>();var channels=new TreeMap<String,Sum>();var payments=new TreeMap<String,Sum>();var sellers=new TreeMap<String,Sum>();
  var total=new Sum();long cards=0;
  for(var s:sales){
   total.add(s.id,0,s.gross,s.discount,s.net);if(s.tier!=null)cards++;
   add(daily,s.day.toString(),s.id,0,s.gross,s.discount,s.net);add(channels,s.channel,s.id,0,s.gross,s.discount,s.net);add(payments,s.payment,s.id,0,s.gross,s.discount,s.net);add(sellers,s.seller,s.id,0,s.gross,s.discount,s.net);
   var orderLines=byOrder.getOrDefault(s.id,List.of());
   if(orderLines.isEmpty()){add(products,"Không có chi tiết đơn",s.id,0,s.gross,s.discount,s.net);continue;}
   BigDecimal weight=orderLines.stream().map(Line::amount).reduce(BigDecimal.ZERO,BigDecimal::add),allocatedNet=BigDecimal.ZERO,allocatedGross=BigDecimal.ZERO;
   for(int i=0;i<orderLines.size();i++){
    var l=orderLines.get(i);boolean last=i==orderLines.size()-1;
    // Allocate whole-VND amounts with the remainder on the last line so every table reconciles.
    var g=last?s.gross.subtract(allocatedGross):weight.signum()==0?BigDecimal.ZERO:s.gross.multiply(l.amount).divide(weight,0,RoundingMode.DOWN);
    var n=last?s.net.subtract(allocatedNet):weight.signum()==0?BigDecimal.ZERO:s.net.multiply(l.amount).divide(weight,0,RoundingMode.DOWN);
    allocatedGross=allocatedGross.add(g);allocatedNet=allocatedNet.add(n);
    String key=s.tier!=null?"Thẻ tháng · "+s.tier:l.name+" [#"+l.product+"] · "+l.kind+(l.child?" · Trẻ em":"");
    add(products,key,s.id,l.quantity,g,g.subtract(n),n);
   }
  }
  return new Report(from,to,channel,seller,new Totals(total.orders.size(),total.gross,total.discount,total.revenue,cards,visits),rows(daily),rows(products),rows(channels),rows(payments),rows(sellers));
 }
 @GetMapping(value="/export",produces="text/csv;charset=UTF-8") @Transactional(readOnly=true)
 public ResponseEntity<String> export(@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="") String channel,@RequestParam(defaultValue="") String seller){
  var r=report(from,to,channel,seller);var csv=new StringBuilder("\uFEFF");
  csv.append("Báo cáo doanh thu,").append(from).append(',').append(to).append("\r\n");
  csv.append("Kênh,").append(cell(channel)).append(",Nhân viên,").append(cell(seller)).append("\r\n");
  csv.append("Số đơn bán,Trước giảm giá,Giảm giá,Doanh thu đã thanh toán,Thẻ tháng bán,Lượt cấp từ thẻ tháng\r\n");
  var t=r.totals;csv.append(t.orders).append(',').append(t.gross).append(',').append(t.discount).append(',').append(t.revenue).append(',').append(t.monthlyCards).append(',').append(t.monthlyVisits).append("\r\n");
  section(csv,"Theo ngày",r.daily);section(csv,"Theo sản phẩm",r.products);section(csv,"Theo kênh",r.channels);section(csv,"Theo thanh toán",r.payments);section(csv,"Theo tài khoản bán",r.sellers);
  return ResponseEntity.ok().header("Cache-Control","no-store").header("Content-Disposition","attachment; filename=business-"+from+"-"+to+".csv").body(csv.toString());
 }
 private static void section(StringBuilder csv,String title,List<Row> rows){csv.append("\r\n").append(title).append("\r\nNhóm,Số đơn,Số lượng mua,Trước giảm giá,Giảm giá,Doanh thu\r\n");for(var r:rows)csv.append(cell(r.name)).append(',').append(r.orders).append(',').append(r.quantity).append(',').append(r.gross).append(',').append(r.discount).append(',').append(r.revenue).append("\r\n");}
 static String cell(String v){v=value(v);if(!v.stripLeading().isEmpty()&&"=+@-".indexOf(v.stripLeading().charAt(0))>=0)v="'"+v;return "\""+v.replace("\"","\"\"")+"\"";}
}
