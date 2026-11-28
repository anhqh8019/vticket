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
import vn.venusgiti.vticket.Requests.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:batchreport;MODE=MSSQLServer;DB_CLOSE_DELAY=-1","app.seed-data=false","app.vietqr.enabled=false"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class BatchReportIntegrationTest {
 @Autowired BatchReportController reports;@Autowired Products products;@Autowired InventoryService inventory;@Autowired BookingService service;@Autowired Tickets tickets;@Autowired Vouchers vouchers;@Autowired JdbcTemplate db;@Autowired MockMvc mvc;
 Product base;TicketBatch batch;String seller;LocalDate day;
 @BeforeEach void init(){day=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));seller="staff-"+UUID.randomUUID();base=product(Kind.TICKET,"Vé gốc");batch=inventory.createBatch(new BatchInput("R-"+UUID.randomUUID().toString().substring(0,12).toUpperCase(Locale.ROOT),base.id,300,day,day.plusYears(1)),"admin");}
 Product product(Kind kind,String name){var p=new Product();p.code="R-"+UUID.randomUUID().toString().substring(0,12);p.name=name;p.kind=kind;p.price=BigDecimal.valueOf(100);return products.saveAndFlush(p);}
 Product combo(String name){var p=product(Kind.COMBO,name);p.comboTicketId=base.id;p.comboBuyQuantity=2;p.comboGiftQuantity=1;return products.saveAndFlush(p);}
 Booking buy(Channel channel,String voucher,LineInput... lines){var b=service.create(new OrderInput("Test","0901234567","",day,voucher,List.of(lines)),channel,seller);service.pay(b.id,channel==Channel.COUNTER?"CASH":"VIETQR","test-ref",seller);return b;}
 BatchReportController.Batch row(BatchReportController.Report r){return r.batches().stream().filter(b->b.id().equals(batch.id)).findFirst().orElseThrow();}
 @Test void mixedCombosVoucherAndChannelsKeepExactTicketOrigins(){
  var a=combo("Combo A");var c=combo("Combo B");var v=new Voucher();v.code="VG-"+UUID.randomUUID().toString().toUpperCase(Locale.ROOT);v.customerName="Test";v.phone="0901234567";v.percentage=10;v.validFrom=Instant.now().minusSeconds(60);v.validUntil=Instant.now().plusSeconds(3600);vouchers.saveAndFlush(v);
  var b=buy(Channel.COUNTER,v.code,new LineInput(base.id,2),new LineInput(a.id,2),new LineInput(c.id,2));
  buy(Channel.ONLINE,"",new LineInput(base.id,1));
  service.create(new OrderInput("Test","","",day,"",List.of(new LineInput(base.id,1))),Channel.COUNTER,seller);
  service.checkIn(service.ticketList(b.id).getFirst().qrToken,seller);
  var r=reports.report(day,day,"",seller,"",batch.id);var s=row(r);
  assertEquals(300,s.total());assertEquals(290,s.available());assertEquals(1,s.reserved());assertEquals(9,s.issued());assertEquals(1,s.used());assertEquals(9,s.periodTickets());assertEquals(2,s.periodOrders());assertEquals(6,s.comboTickets());assertEquals(8,s.voucherTickets());assertEquals(0,s.unknownTickets());assertEquals(9,r.groups().stream().mapToLong(BatchReportController.Group::tickets).sum());
  var detail=reports.tickets(batch.id,day,day,"COUNTER",seller,v.code,0);assertEquals(8,detail.total());assertEquals(2,detail.configuredCombos().size());assertEquals(3,detail.tickets().stream().filter(t->t.origin().equals("Combo: Combo A [#"+a.id+"]")).count());assertEquals(3,detail.tickets().stream().filter(t->t.origin().equals("Combo: Combo B [#"+c.id+"]")).count());assertTrue(detail.tickets().stream().allMatch(t->t.attribution().equals("EXACT")&&t.voucher().equals(v.code)));assertTrue(tickets.findByBookingId(b.id).stream().allMatch(t->t.bookingLineId!=null));
  assertEquals(1,row(reports.report(day,day,"ONLINE",seller,"",batch.id)).periodTickets());assertEquals(8,row(reports.report(day,day,"",seller,v.code,batch.id)).periodTickets());assertEquals(0,row(reports.report(day.minusDays(1),day.minusDays(1),"",seller,"",batch.id)).periodTickets());assertEquals(9,row(reports.report(day.minusDays(1),day.minusDays(1),"",seller,"",batch.id)).issued());
 }
 @Test void oldMixedSourcesAreUnknownButSingleComboCanBeIdentified(){
  var a=combo("Legacy A");var c=combo("Legacy B");var mixed=buy(Channel.COUNTER,"",new LineInput(a.id,2),new LineInput(c.id,2));var single=buy(Channel.COUNTER,"",new LineInput(a.id,2));
  db.update("UPDATE tickets SET booking_line_id=NULL WHERE booking_id IN (?,?)",mixed.id,single.id);
  var r=reports.report(day,day,"",seller,"",batch.id);assertEquals(6,row(r).unknownTickets());assertEquals(3,row(r).comboTickets());var detail=reports.tickets(batch.id,day,day,"",seller,"",0);
  assertTrue(detail.tickets().stream().filter(t->t.orderId().equals(mixed.id)).allMatch(t->t.attribution().equals("UNKNOWN")));assertTrue(detail.tickets().stream().filter(t->t.orderId().equals(single.id)).allMatch(t->t.attribution().equals("LEGACY_SINGLE")&&t.origin().equals("Combo: Legacy A [#"+a.id+"]")));
 }
 @Test void detailPaginationAndCsvDoNotStopAt200Tickets(){
  buy(Channel.COUNTER,"",new LineInput(base.id,205));assertEquals(205,row(reports.report(day,day,"",seller,"",batch.id)).periodTickets());assertEquals(100,reports.tickets(batch.id,day,day,"",seller,"",0).tickets().size());assertEquals(100,reports.tickets(batch.id,day,day,"",seller,"",1).tickets().size());assertEquals(5,reports.tickets(batch.id,day,day,"",seller,"",2).tickets().size());
  var csv=reports.exportTickets(batch.id,day,day,"",seller,"").getBody();assertNotNull(csv);assertEquals(208,csv.lines().count());assertTrue(csv.startsWith("\uFEFF"));assertTrue(reports.export(day,day,"",seller,"",batch.id).getBody().contains(batch.code));
 }
 @Test void allHistoryIncludesOutsidePeriodUndatedAndMissingTicketRecords(){
  var old=buy(Channel.COUNTER,"",new LineInput(base.id,2));
  db.update("UPDATE bookings SET paid_at=? WHERE id=?",day.minusYears(2).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toOffsetDateTime(),old.id);
  var undated=buy(Channel.COUNTER,"",new LineInput(base.id,1));db.update("UPDATE bookings SET paid_at=NULL WHERE id=?",undated.id);
  var orphan=buy(Channel.COUNTER,"",new LineInput(base.id,1));db.update("DELETE FROM tickets WHERE booking_id=?",orphan.id);
  var removed=buy(Channel.COUNTER,"",new LineInput(base.id,1));db.update("DELETE FROM tickets WHERE booking_id=?",removed.id);db.update("UPDATE ticket_stock SET sold_order_id=NULL WHERE sold_order_id=?",removed.id);db.update("DELETE FROM booking_lines WHERE booking_id=?",removed.id);db.update("DELETE FROM bookings WHERE id=?",removed.id);
  var cancelled=buy(Channel.COUNTER,"",new LineInput(base.id,1));db.update("UPDATE bookings SET status='CANCELLED' WHERE id=?",cancelled.id);
  var scoped=reports.tickets(batch.id,day,day,"",seller,"",0);assertEquals(0,scoped.total());assertEquals(6,scoped.issuedInBatch());assertEquals(2,scoped.missingTicketRecords());
  var all=reports.tickets(batch.id,day,day,"ONLINE","other-seller","other-voucher",0,true);assertEquals(6,all.total());assertTrue(all.filter().allHistory());assertEquals("",all.filter().channel());assertEquals("",all.filter().seller());assertEquals("",all.filter().voucher());
  assertTrue(all.tickets().stream().anyMatch(t->undated.id.equals(t.orderId())&&t.paidAt()==null&&t.hasTicket()));
  assertEquals(2,all.tickets().stream().filter(t->!t.hasTicket()&&t.attribution().equals("MISSING_TICKET")).count());
  assertTrue(all.tickets().stream().anyMatch(t->t.orderId()==null&&!t.hasTicket()));assertTrue(all.tickets().stream().anyMatch(t->cancelled.id.equals(t.orderId())&&t.orderStatus().equals("CANCELLED")));
  var csv=reports.exportTickets(batch.id,day,day,"ONLINE","other-seller","other-voucher",true).getBody();assertNotNull(csv);assertTrue(csv.contains("Toàn bộ lịch sử"));assertEquals(9,csv.lines().count());
 }
 @Test void dateRangeAndRoleValidation()throws Exception{
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reports.report(day,day.minusDays(1),"","","",""));assertThrows(org.springframework.web.server.ResponseStatusException.class,()->reports.tickets(batch.id,day,day,"","","",-1));
  String url="/api/admin/reports/batches?from="+day+"&to="+day;
  mvc.perform(get(url).with(httpBasic("staff","demo-staff-change-me"))).andExpect(status().isForbidden());mvc.perform(get(url).with(httpBasic("admin","demo-admin-change-me"))).andExpect(status().isOk());
 }
}
