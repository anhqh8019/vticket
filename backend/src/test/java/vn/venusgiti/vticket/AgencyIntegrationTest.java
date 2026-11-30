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
import java.util.concurrent.*;
import vn.venusgiti.vticket.Domain.*;
import vn.venusgiti.vticket.Requests.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:agency;MODE=MSSQLServer;DB_CLOSE_DELAY=-1","app.seed-data=false","app.vietqr.enabled=false"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class AgencyIntegrationTest {
 @Autowired AgencyService agency;@Autowired InventoryService inventory;@Autowired BookingService sales;@Autowired Products products;@Autowired Tickets tickets;@Autowired Bookings bookings;@Autowired TicketStock stock;@Autowired AgencyIssues issues;@Autowired TicketPdfService pdf;@Autowired JdbcTemplate db;@Autowired MockMvc mvc;@Autowired BusinessReportController business;@Autowired BatchReportController batchReports;
 Product product;LocalDate day;String admin,staff;
 @BeforeEach void init(){day=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));admin="admin-"+UUID.randomUUID();staff="staff-"+UUID.randomUUID();product=new Product();product.code="AG-"+UUID.randomUUID().toString().substring(0,20);product.name="Vé đại lý thử";product.kind=Kind.TICKET;product.price=BigDecimal.valueOf(100);product=products.saveAndFlush(product);}
 AgencyService.Create input(int quantity,boolean confirmed){return new AgencyService.Create("Công ty test","0901234567","AG-"+UUID.randomUUID().toString().substring(0,15).toUpperCase(Locale.ROOT),product.id,quantity,day,day.plusMonths(2),BigDecimal.valueOf(1000),"BANK-TEST",confirmed);}
 AgencyService.View lot(int quantity){return agency.create(input(quantity,true),admin);}
 AgencyService.IssueInput issue(int n){return new AgencyService.IssueInput(UUID.randomUUID().toString(),n,"Khách đoàn","Ghi chú test");}
 @Test void privateStockCannotBeConsumedByRetailOrComboAndDayIssueDoesNotChargeAgain()throws Exception{
  var lot=lot(5);var retail=new OrderInput("Khách lẻ","","",day,"",List.of(new LineInput(product.id,1)));
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->sales.create(retail,Channel.ONLINE,"guest"));
  var combo=new Product();combo.code="C-"+UUID.randomUUID().toString().substring(0,15);combo.name="Combo";combo.kind=Kind.COMBO;combo.price=BigDecimal.TEN;combo.comboTicketId=product.id;combo.comboBuyQuantity=1;combo.comboGiftQuantity=0;products.saveAndFlush(combo);
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->sales.create(new OrderInput("Combo","","",day,"",List.of(new LineInput(combo.id,1))),Channel.COUNTER,staff));
  var req=issue(2);var first=agency.issue(lot.batchId(),req,staff);var repeat=agency.issue(lot.batchId(),req,staff);assertEquals(first.bookingId(),repeat.bookingId());assertTrue(repeat.repeated());assertEquals(3,agency.view(lot.batchId()).remaining());assertEquals(2,agency.view(lot.batchId()).issued());
  var order=bookings.findById(first.bookingId()).orElseThrow();assertEquals(Status.PAID,order.status);assertEquals(Channel.AGENCY,order.channel);assertEquals("AGENCY_PASS",order.paymentMethod);assertEquals(0,order.total.signum());assertEquals(day,order.visitDate);
  var issued=tickets.findByBookingId(first.bookingId());assertEquals(2,issued.size());assertTrue(issued.stream().allMatch(t->t.batchCode.equals(lot.code())&&t.bookingLineId!=null));assertTrue(pdf.generate(first.accessToken()).length>1000);
  sales.checkIn(issued.getFirst().qrToken,staff);assertThrows(org.springframework.web.server.ResponseStatusException.class,()->sales.checkIn(issued.getFirst().qrToken,staff));
  var prepaid=business.report(day,day,"AGENCY",admin,"");assertEquals(1,prepaid.totals().orders());assertEquals(0,BigDecimal.valueOf(1000).compareTo(prepaid.totals().revenue()));assertEquals(0,business.report(day,day,"AGENCY",staff,"").totals().orders());
  var report=agency.report(day,day,lot.batchId(),0);assertEquals(2,report.periodTickets());assertEquals(1,report.periodIssues());assertEquals(1,report.issues().size());assertTrue(agency.csv(day,day,lot.batchId()).contains(lot.code()));assertTrue(batchReports.tickets(lot.batchId(),day,day,"AGENCY",staff,"",0).tickets().stream().allMatch(t->t.attribution().equals("AGENCY_PASS")));
 }
 @Test void quantitiesDatesPauseAndIdempotencyFingerprintAreEnforced(){
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->agency.create(input(5,false),admin));
  var lot=lot(3);var req=issue(2);agency.issue(lot.batchId(),req,staff);assertThrows(org.springframework.web.server.ResponseStatusException.class,()->agency.issue(lot.batchId(),new AgencyService.IssueInput(req.requestId(),1,req.guestName(),req.note()),staff));
  var failed=issue(2);assertThrows(org.springframework.web.server.ResponseStatusException.class,()->agency.issue(lot.batchId(),failed,staff));assertFalse(issues.existsById(failed.requestId()));assertEquals(1,agency.view(lot.batchId()).remaining());
  agency.active(lot.batchId(),false,admin);assertThrows(org.springframework.web.server.ResponseStatusException.class,()->agency.issue(lot.batchId(),issue(1),staff));agency.active(lot.batchId(),true,admin);
  db.update("UPDATE ticket_batches SET valid_until=? WHERE id=?",day.minusDays(1),lot.batchId());assertThrows(org.springframework.web.server.ResponseStatusException.class,()->agency.issue(lot.batchId(),issue(1),staff));assertEquals("EXPIRED",agency.view(lot.batchId()).status());assertTrue(agency.issue(lot.batchId(),req,staff).repeated());
 }
 @Test void concurrentCountersCannotOverIssue()throws Exception{
  var lot=lot(5);var executor=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
  try{var work=new ArrayList<Future<Boolean>>();for(int i=0;i<2;i++)work.add(executor.submit(()->{gate.await();try{agency.issue(lot.batchId(),issue(4),staff);return true;}catch(org.springframework.web.server.ResponseStatusException e){return false;}}));gate.countDown();int successes=0;for(var f:work)if(f.get(30,TimeUnit.SECONDS))successes++;assertEquals(1,successes);assertEquals(1,agency.view(lot.batchId()).remaining());assertEquals(4,agency.view(lot.batchId()).issued());}finally{executor.shutdownNow();}
 }
 @Test void staffCanIssueAndReportButCannotCreateLots()throws Exception{
  mvc.perform(post("/api/admin/agency/lots").with(httpBasic("staff","demo-staff-change-me")).with(csrf()).contentType("application/json").content("{}")).andExpect(status().isForbidden());
  mvc.perform(get("/api/staff/agency/lots").with(httpBasic("staff","demo-staff-change-me"))).andExpect(status().isOk());mvc.perform(get("/api/staff/agency/report?from="+day+"&to="+day).with(httpBasic("staff","demo-staff-change-me"))).andExpect(status().isOk());
 }
}
