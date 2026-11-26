package vn.venusgiti.vticket;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import vn.venusgiti.vticket.Domain.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:businessreport;MODE=MSSQLServer;DB_CLOSE_DELAY=-1","app.seed-data=false"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class BusinessReportIntegrationTest {
 @Autowired BusinessReportController reports;@Autowired Bookings bookings;@Autowired Products products;@Autowired JdbcTemplate db;@Autowired MockMvc mvc;
 Product product;
 static final LocalDate DAY=LocalDate.of(2026,11,26);
 @BeforeEach void setup(){db.update("DELETE FROM monthly_pass_days");db.update("DELETE FROM monthly_passes");db.update("DELETE FROM booking_lines");db.update("DELETE FROM bookings");product=new Product();product.code=UUID.randomUUID().toString();product.name="Test report";product.kind=Kind.TICKET;product.price=BigDecimal.ONE;product=products.saveAndFlush(product);}
 Booking sale(String instant,String method,Status status,int gross,int net,Channel channel,String seller,int... amounts){var b=new Booking();b.id=UUID.randomUUID().toString();b.accessToken=UUID.randomUUID().toString();b.customerName="Test";b.phone="";b.visitDate=DAY.plusDays(30);b.channel=channel;b.status=status;b.createdAt=Instant.parse("2026-01-01T00:00:00Z");b.expiresAt=b.createdAt.plusSeconds(900);b.paidAt=Instant.parse(instant);b.paymentMethod=method;b.soldBy=seller;b.subtotal=BigDecimal.valueOf(gross);b.discount=BigDecimal.valueOf(gross-net);b.total=BigDecimal.valueOf(net);for(int amount:amounts){var l=new BookingLine();l.productId=product.id;l.name="Item "+amount;l.kind=Kind.TICKET;l.quantity=1;l.unitPrice=BigDecimal.valueOf(amount);l.includedServices="";b.lines.add(l);}return bookings.saveAndFlush(b);}
 @Test void fullPeriodUsesPaidTimeVietnamBoundariesAndNo200Limit(){
  for(int i=0;i<205;i++)sale("2026-11-25T17:00:00Z","CASH",Status.PAID,100,90,Channel.COUNTER,"staff",100);
  sale("2026-11-26T16:59:59Z","VIETQR",Status.PAID,100,100,Channel.ONLINE,"guest",100);
  sale("2026-11-25T16:59:59Z","CASH",Status.PAID,1000,1000,Channel.COUNTER,"staff",1000);
  sale("2026-11-26T17:00:00Z","CASH",Status.PAID,1000,1000,Channel.COUNTER,"staff",1000);
  sale("2026-11-26T10:00:00Z","CASH",Status.CANCELLED,1000,1000,Channel.COUNTER,"staff",1000);
  var r=reports.report(DAY,DAY,"","");assertEquals(206,r.totals().orders());assertEquals(0,BigDecimal.valueOf(18550).compareTo(r.totals().revenue()));assertEquals(DAY.toString(),r.daily().getFirst().name());assertEquals(205,reports.report(DAY,DAY,"COUNTER","staff").totals().orders());assertEquals(0,reports.report(DAY,DAY,"ONLINE","staff").totals().orders());
 }
 @Test void monthlySaleCountedOnceAndProductAllocationReconciles(){
  var parent=sale("2026-11-26T10:00:00Z","CASH",Status.PAID,1200,1200,Channel.COUNTER,"admin",1200);
  db.update("INSERT INTO monthly_passes(booking_id,qr_token,tier,ticket_product_id,holder_name,ticket_name,created_at) VALUES(?,?,?,?,?,?,?)",parent.id,UUID.randomUUID().toString(),"GOLD",product.id,"Test","Ticket",OffsetDateTime.now());
  sale("2026-11-26T10:00:00Z","MONTHLY_PASS",Status.PAID,0,0,Channel.COUNTER,"staff",0);
  sale("2026-11-26T10:00:00Z","VIETQR",Status.PAID,3,2,Channel.ONLINE,"guest",1,2);
  sale("2026-11-26T10:00:00Z","ZERO",Status.PAID,0,0,Channel.ONLINE,"guest",0);
  var r=reports.report(DAY,DAY,"","");assertEquals(3,r.totals().orders());assertEquals(1,r.totals().monthlyCards());assertEquals(1,r.totals().monthlyVisits());assertEquals(0,BigDecimal.valueOf(1202).compareTo(r.totals().revenue()));assertTrue(r.products().stream().anyMatch(p->p.name().equals("Thẻ tháng · GOLD")));
  for(var rows:List.of(r.products(),r.channels(),r.payments(),r.sellers(),r.daily()))assertEquals(0,r.totals().revenue().compareTo(rows.stream().map(BusinessReportController.Row::revenue).reduce(BigDecimal.ZERO,BigDecimal::add)));
 }
 @Test void validationAuthorizationAndCsv()throws Exception{
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reports.report(DAY,DAY.minusDays(1),"",""));
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reports.report(DAY,DAY.plusDays(367),"",""));
  mvc.perform(get("/api/admin/reports/business?from=2026-11-26&to=2026-11-26").with(httpBasic("staff","demo-staff-change-me"))).andExpect(status().isForbidden());
  mvc.perform(get("/api/admin/reports/business?from=2026-11-26&to=2026-11-26").with(httpBasic("admin","demo-admin-change-me"))).andExpect(status().isOk()).andExpect(jsonPath("$.totals.orders").value(0));
  mvc.perform(get("/api/admin/reports/business/export?from=2026-11-26&to=2026-11-26").with(httpBasic("admin","demo-admin-change-me"))).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
  assertEquals("\"'=1+2\"",BusinessReportController.cell("=1+2"));assertEquals("\"a\"\"b\"",BusinessReportController.cell("a\"b"));
 }
}
