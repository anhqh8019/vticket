package vn.venusgiti.vticket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import vn.venusgiti.vticket.Domain.*;
import vn.venusgiti.vticket.Requests.*;
@EnabledIfEnvironmentVariable(named="SQLSERVER_TEST_URL",matches=".+")
@SpringBootTest(properties={"spring.datasource.url=${SQLSERVER_TEST_URL}","spring.datasource.username=sa","spring.datasource.password=${SQLSERVER_TEST_PASSWORD}","app.admin-password=sql-test-admin-only","app.staff-password=sql-test-staff-only","app.seed-data=false"})
class SqlServerSmokeTest {

 @org.springframework.test.context.DynamicPropertySource
 static void seedPreviousVersion(org.springframework.test.context.DynamicPropertyRegistry registry) throws Exception {
  String url=System.getenv("SQLSERVER_TEST_URL");String password=System.getenv("SQLSERVER_TEST_PASSWORD");
  org.flywaydb.core.Flyway.configure().dataSource(url,"sa",password).locations("classpath:db/migration/sqlserver").target("1").load().migrate();
  try(var connection=java.sql.DriverManager.getConnection(url,"sa",password);var statement=connection.createStatement()){
   statement.executeUpdate("INSERT INTO products(code,name,kind,price,active) VALUES('CI-LEGACY','Legacy ticket','TICKET',100000,1)");
   statement.executeUpdate("INSERT INTO bookings(id,access_token,customer_name,phone,visit_date,channel,status,discount_percent,subtotal,discount,total,created_at,expires_at) VALUES('ci-legacy-order','ci-legacy-token','Legacy guest','0900000000',CURRENT_TIMESTAMP,'COUNTER','PAID',0,200000,0,200000,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
   statement.executeUpdate("INSERT INTO tickets(id,booking_id,qr_token,product_name,included_services,visit_date) VALUES('ci-old-1','ci-legacy-order','ci-qr-old-1','Legacy ticket','',CURRENT_TIMESTAMP),('ci-old-2','ci-legacy-order','ci-qr-old-2','Legacy ticket','',CURRENT_TIMESTAMP)");
  }
 }
 @Autowired Tickets tickets; @Autowired InventoryService inventory; @Autowired TicketPdfService pdf; @Autowired Products products;@Autowired Vouchers vouchers;@Autowired BookingService service;
 @Test void migrateAndSellWithSingleUseVoucher() throws Exception {assertNull(tickets.findById("ci-old-1").orElseThrow().stockId);assertNull(tickets.findById("ci-old-2").orElseThrow().stockId);Product p=new Product();p.code="CI-"+UUID.randomUUID();p.name="Vé kiểm thử SQL Server";p.kind=Kind.TICKET;p.price=BigDecimal.valueOf(250000);products.saveAndFlush(p);var date=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));inventory.createBatch(new BatchInput("CI-"+UUID.randomUUID().toString().substring(0,12).toUpperCase(Locale.ROOT),p.id,5,date,date.plusYears(1)),"test");Voucher v=new Voucher();v.code="CI-"+UUID.randomUUID().toString().toUpperCase(Locale.ROOT);v.customerName="Khách CI";v.phone="0900000000";v.percentage=10;v.validFrom=Instant.now().minusSeconds(60);v.validUntil=Instant.now().plusSeconds(3600);vouchers.saveAndFlush(v);var b=service.create(new OrderInput("Khách CI","0900000000","",LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")),v.code,List.of(new LineInput(p.id,2))),Channel.COUNTER,"staff");assertEquals(0,BigDecimal.valueOf(450000).compareTo(b.total));service.cash(b.id,"staff");var t=service.ticketList(b.id);assertEquals(2,t.size());assertNotNull(t.get(0).ticketCode);assertTrue(pdf.generate(b.accessToken).length>1000);service.checkIn(t.get(0).qrToken,"staff");assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.checkIn(t.get(0).qrToken,"staff"));assertEquals(b.id,vouchers.findById(v.id).orElseThrow().usedOrderId);}

 @Autowired BatchReportController batchReports;
 @Autowired BusinessReportController businessReports;
 @Test void businessReportRunsOnSqlServer(){var day=LocalDate.of(2026,11,26);var b=new Booking();b.id=UUID.randomUUID().toString();b.accessToken=UUID.randomUUID().toString();b.customerName="Report SQL";b.phone="";b.visitDate=day;b.channel=Channel.COUNTER;b.status=Status.PAID;b.createdAt=Instant.parse("2026-11-01T00:00:00Z");b.expiresAt=b.createdAt.plusSeconds(900);b.paidAt=Instant.parse("2026-11-25T17:00:00Z");b.paymentMethod="CASH";b.soldBy="report-sql-only";b.subtotal=BigDecimal.valueOf(123);b.discount=BigDecimal.ZERO;b.total=b.subtotal;bookings.saveAndFlush(b);var r=businessReports.report(day,day,"COUNTER","report-sql-only");assertEquals(1,r.totals().orders());assertEquals(0,b.total.compareTo(r.totals().revenue()));assertEquals(day.toString(),r.daily().getFirst().name());}

 @Autowired AgencyService agency;
 @Test void agencyPrivateStockAndIdempotentIssueOnSqlServer(){var p=new Product();p.code="AG-"+UUID.randomUUID().toString().substring(0,20);p.name="Agency SQL";p.kind=Kind.TICKET;p.price=BigDecimal.valueOf(100);products.saveAndFlush(p);var d=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));var lot=agency.create(new AgencyService.Create("Agency SQL","0901234567","AG-"+UUID.randomUUID().toString().substring(0,15).toUpperCase(Locale.ROOT),p.id,5,d,d.plusMonths(1),BigDecimal.valueOf(500),"TEST",true),"admin");assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.create(new OrderInput("Retail","","",d,"",List.of(new LineInput(p.id,1))),Channel.ONLINE,"guest"));var req=new AgencyService.IssueInput(UUID.randomUUID().toString(),2,"Group","");var first=agency.issue(lot.batchId(),req,"staff");assertEquals(first.bookingId(),agency.issue(lot.batchId(),req,"staff").bookingId());assertEquals(3,agency.view(lot.batchId()).remaining());assertEquals(2,agency.report(d,d,lot.batchId(),0).periodTickets());assertTrue(agency.csv(d,d,lot.batchId()).contains(lot.code()));assertEquals(0,bookings.findById(first.bookingId()).orElseThrow().total.signum());}

 @Autowired MonthlyService monthly;
 @Test void monthlySqlServerSelectedDatesAndIdempotentIssuance()throws Exception{
  var p=new Product();p.code="MONTH-"+UUID.randomUUID().toString().substring(0,20);p.name="Vé tháng SQL";p.kind=Kind.TICKET;p.price=BigDecimal.valueOf(100);products.saveAndFlush(p);
  var date=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));var batch=inventory.createBatch(new BatchInput("MONTH-"+UUID.randomUUID().toString().substring(0,12).toUpperCase(Locale.ROOT),p.id,3,date,date.plusYears(1)),"admin");
  monthly.save(MonthlyDomain.Tier.GOLD,new MonthlyService.PlanInput(p.id,BigDecimal.valueOf(100),BigDecimal.valueOf(150),true),"admin");
  var dates=new ArrayList<LocalDate>();for(int i=0;i<12;i++)dates.add(date.plusDays(i));
  for(var d:new ArrayList<>(dates))if(d.getDayOfWeek().getValue()<6){var weekend=d.with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));if(!dates.contains(weekend))dates.add(weekend);}
  var b=monthly.sell(new MonthlyService.SaleInput(MonthlyDomain.Tier.GOLD,"Khách SQL tháng","0901234567","",dates),"staff");service.cash(b.id,"staff");assertTrue(pdf.generate(b.accessToken).length>1000);
  var in=new MonthlyService.RedeemInput(monthly.view(b.id).qrToken(),true,false);var first=monthly.redeem(in,"staff");assertEquals(1,first.tickets().size());assertEquals(first.accessToken(),monthly.redeem(in,"staff").accessToken());assertTrue(pdf.generate(first.accessToken()).length>1000);var batchReport=batchReports.report(date,date,"COUNTER","staff","",batch.id);assertEquals(1,batchReport.batches().getFirst().monthlyTickets());var page=batchReports.tickets(batch.id,date,date,"COUNTER","staff","",0);assertEquals("Thẻ tháng",page.tickets().getFirst().origin());assertEquals("MONTHLY_PASS",page.tickets().getFirst().attribution());var allHistory=batchReports.tickets(batch.id,date.minusYears(2),date.minusYears(2),"ONLINE","not-the-seller","not-the-voucher",0,true);assertEquals(1,allHistory.total());assertTrue(allHistory.filter().allHistory());assertEquals("Thẻ tháng",allHistory.tickets().getFirst().origin());assertTrue(batchReports.exportTickets(batch.id,date,date,"COUNTER","staff","").getBody().contains("Thẻ tháng"));service.checkIn(first.tickets().getFirst().qrToken,"staff");
 }

 @Autowired PaymentIntents paymentIntents; @Autowired VietQrPaymentService payments;
 @Test void bankCallbackMigratesAndIssuesOnce() throws Exception {
  Product p=new Product();p.code="BANK-"+UUID.randomUUID().toString().substring(0,20);p.name="Vé VietQR SQL Server";p.kind=Kind.TICKET;p.price=BigDecimal.valueOf(100000);products.saveAndFlush(p);
  var date=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));inventory.createBatch(new BatchInput("BANK-"+UUID.randomUUID().toString().substring(0,12).toUpperCase(Locale.ROOT),p.id,3,date,date.plusYears(1)),"test");
  var b=service.create(new OrderInput("Khách SQL","0900000000","",date,"",List.of(new LineInput(p.id,2))),Channel.ONLINE,"test");
  PaymentIntent intent=new PaymentIntent();intent.id="SQL"+UUID.randomUUID().toString().replace("-","").substring(0,10).toUpperCase(Locale.ROOT);intent.bookingId=b.id;intent.state=IntentState.READY;intent.amount=b.total;intent.bankCode="MB";intent.bankAccount="000000000000";intent.accountName="SQL TEST";intent.content="VT"+intent.id;intent.createdAt=Instant.now();intent.expiresAt=b.expiresAt;intent.attemptId=UUID.randomUUID().toString();intent.attemptStartedAt=Instant.now();paymentIntents.saveAndFlush(intent);
  // Set the same payment selection normally persisted by initiate(), without calling a live bank.
  selectVietQr(b.id);
  var request=new VietQrCallbackController.SyncRequest(intent.bankAccount,b.total,"C",intent.content,"sql-"+UUID.randomUUID(),System.currentTimeMillis(),"ref-"+UUID.randomUUID(),intent.id,null,null,null,null,null);
  var first=payments.callback(request);var duplicate=payments.callback(request);assertEquals(ReceiptState.APPLIED,first.state);assertEquals(first.id,duplicate.id);assertEquals(2,service.ticketList(b.id).size());assertTrue(pdf.generate(b.accessToken).length>1000);
 }
 @Autowired VietinBankReceipts vietinbankReceipts;
 @Autowired VietinBankIntents vietinbankIntents;
 @Test void vietinbankTablesAndSettlementWorkOnSqlServer(){
  var p=new Product();p.code="VTB-"+UUID.randomUUID().toString().substring(0,20);p.name="VietinBank SQL";p.kind=Kind.TICKET;p.price=BigDecimal.valueOf(100000);products.saveAndFlush(p);
  var d=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));inventory.createBatch(new BatchInput("VTB-"+UUID.randomUUID().toString().substring(0,12).toUpperCase(Locale.ROOT),p.id,3,d,d.plusYears(1)),"test");
  var b=service.create(new OrderInput("Khách SQL",null,"",d,null,List.of(new LineInput(p.id,1))),Channel.ONLINE,"test");
  var props=VietinBankTestKeys.properties();var bank=new VietinBankService(bookings,service,vietinbankIntents,vietinbankReceipts,callbackLocks,props,java.time.Clock.systemUTC());
  var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
  var view=tx.execute(status->bank.initiate(b.accessToken));
  var input=new VietinBankController.NotifyRequest("sql-"+UUID.randomUUID(),"9111","sql-"+UUID.randomUUID(),LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss")),"C",null,null,null,null,null,props.receivingAccount(),null,null,null,"100000",null,view.content(),"VND","service-test-after-verified");
  assertEquals("00",tx.execute(status->bank.receive(input)));assertEquals("00",tx.execute(status->bank.receive(input)));
  assertEquals("VIETINBANK",bookings.findById(b.id).orElseThrow().paymentMethod);assertEquals(1,service.ticketList(b.id).size());assertEquals("APPLIED",vietinbankReceipts.findByProviderIdAndTransId("9111",input.transId()).orElseThrow().state);
 }
 @Autowired CallbackLocks callbackLocks;
 @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager; @Autowired Bookings bookings;
 private void selectVietQr(String id){new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status->bookings.lockId(id).orElseThrow().paymentMethod="VIETQR");}

 @Test void importSmileIdentifiersOnSqlServer(){
  var p=new Product();p.code="SM-"+UUID.randomUUID().toString().substring(0,20);p.name="Vé Smile SQL";p.kind=Kind.TICKET;p.price=BigDecimal.valueOf(100000);products.saveAndFlush(p);var date=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));var key=UUID.randomUUID().toString().substring(0,12);var serial="VN"+key;var barcode="0000"+key;
  var batch=inventory.importSmile(new SmileBatchInput("SM-"+key.toUpperCase(Locale.ROOT),p.id,"SM-01","Loại vé Smile",date,date.plusYears(1),List.of(new SmileCodeInput(serial,barcode))),"admin");assertFalse(batch.active);inventory.active(batch.id,true,"admin");var b=service.create(new OrderInput("Khách Smile","0900000000","",date,"",List.of(new LineInput(p.id,1))),Channel.COUNTER,"staff");service.cash(b.id,"staff");var ticket=service.ticketList(b.id).getFirst();assertEquals(serial,ticket.smileSerial);assertEquals(barcode,ticket.smileBarcode);assertEquals("SM-01",ticket.smileTicketTypeCode);assertEquals("SMILE",ticket.source);
  assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->inventory.importSmile(new SmileBatchInput("DUP-"+key.toUpperCase(Locale.ROOT),p.id,"SM-01","Loại vé Smile",date,date.plusYears(1),List.of(new SmileCodeInput(serial,"other-"+key))),"admin"));
 }

 @Test void comboConsumesReferencedStockIncludingGift(){var base=new Product();base.code="CB-"+UUID.randomUUID().toString().substring(0,20);base.name="Vé combo SQL";base.kind=Kind.TICKET;base.price=BigDecimal.valueOf(500000);products.saveAndFlush(base);var date=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));inventory.createBatch(new BatchInput("CB-"+UUID.randomUUID().toString().substring(0,20).toUpperCase(Locale.ROOT),base.id,11,date,date.plusYears(1)),"admin");var combo=new Product();combo.code="C-"+UUID.randomUUID().toString().substring(0,20);combo.name="Mua 10 tặng 1";combo.kind=Kind.COMBO;combo.price=BigDecimal.valueOf(450000);combo.comboTicketId=base.id;combo.comboBuyQuantity=10;combo.comboGiftQuantity=1;products.saveAndFlush(combo);var b=service.create(new OrderInput("Khách combo","0900000000","",date,"",List.of(new LineInput(combo.id,10))),Channel.COUNTER,"staff");assertEquals(0,BigDecimal.valueOf(4500000).compareTo(b.total));service.cash(b.id,"staff");assertEquals(11,service.ticketList(b.id).size());}

 @Test void dealer500UsesSqlInventory(){var base=new Product();base.code="DL-"+UUID.randomUUID().toString().substring(0,20);base.name="Đại lý SQL";base.kind=Kind.TICKET;base.price=BigDecimal.valueOf(250000);products.saveAndFlush(base);var date=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));inventory.createBatch(new BatchInput("DL-"+UUID.randomUUID().toString().substring(0,20).toUpperCase(Locale.ROOT),base.id,500,date,date.plusYears(1)),"admin");var combo=new Product();combo.code="DLC-"+UUID.randomUUID().toString().substring(0,20);combo.name="Đại lý 500";combo.kind=Kind.COMBO;combo.price=BigDecimal.valueOf(250000);combo.comboTicketId=base.id;combo.comboBuyQuantity=500;combo.comboGiftQuantity=0;products.saveAndFlush(combo);var b=service.create(new OrderInput("Đại lý","0900000000","",date,"",List.of(new LineInput(combo.id,500))),Channel.COUNTER,"staff");service.cash(b.id,"staff");assertEquals(500,service.ticketList(b.id).size());assertEquals(0,b.total.compareTo(BigDecimal.valueOf(125000000)));}

 @Test void smileSqlGatewayInsertsIdempotentlyAndRollsBackConflicts() throws Exception {
  String url=System.getenv("SQLSERVER_TEST_URL"),password=System.getenv("SQLSERVER_TEST_PASSWORD");
  try(var c=java.sql.DriverManager.getConnection(url,"sa",password);var st=c.createStatement()){
   st.execute("IF SCHEMA_ID('smile_ci') IS NULL EXEC('CREATE SCHEMA smile_ci')");
   st.execute("CREATE TABLE smile_ci.TicketOnsen(SeqNo INT IDENTITY(1,1) PRIMARY KEY,BarCode VARCHAR(128) NOT NULL UNIQUE,Serial VARCHAR(128) NOT NULL UNIQUE,PkgCode VARCHAR(64) NOT NULL,FromDate DATETIME NOT NULL,ToDate DATETIME NOT NULL,IsWeekday BIT,IsChild BIT,Note NVARCHAR(100),IsCancel BIT,CancelTime DATETIME,CancelBy VARCHAR(50),CancelNote NVARCHAR(100),IsLoss BIT,LossTime DATETIME,LossBy VARCHAR(50),LossNote NVARCHAR(100),CreateClerkID VARCHAR(50),CreateTime DATETIME,LastChangeClerkID VARCHAR(50),LastChangeTime DATETIME,HotelID VARCHAR(50) NULL DEFAULT 'SHOULD-NOT-BE-USED',Disabled BIT)");
  }
  var props=new SmileProperties(true,url,"sa",password,"smile_ci","TicketOnsen","TEST-HOTEL","TEST-CLERK","FIELD_NAMES",false);var client=new SmileSqlClient(props,Clock.systemUTC());assertEquals(23,client.inspect().size());var date=LocalDate.now();var codes=List.of(new SmileGateway.Code("one","1000000001","VNTEST001"),new SmileGateway.Code("two","1000000002","VNTEST002"));var batch=new SmileGateway.Batch("CI-SMILE","HK",date,date.plusYears(1),false,false,codes);var first=client.sync(batch);var retry=client.sync(batch);assertEquals(first,retry);assertEquals(2,first.size());
  var conflict=new SmileGateway.Batch("CI-CONFLICT","OTHER",date,date.plusYears(1),false,false,List.of(new SmileGateway.Code("three","1000000003","VNTEST003"),codes.getFirst()));assertThrows(IllegalStateException.class,()->client.sync(conflict));
  try(var c=java.sql.DriverManager.getConnection(url,"sa",password);var st=c.createStatement();var rs=st.executeQuery("SELECT COUNT(*) FROM smile_ci.TicketOnsen")){rs.next();assertEquals(2,rs.getInt(1));}
  try(var c=java.sql.DriverManager.getConnection(url,"sa",password);var st=c.createStatement();var rs=st.executeQuery("SELECT COUNT(*) FROM smile_ci.TicketOnsen WHERE HotelID IS NULL")){assertTrue(rs.next());assertEquals(2,rs.getInt(1));}
  try(var c=java.sql.DriverManager.getConnection(url,"sa",password);var st=c.createStatement()){st.execute("UPDATE smile_ci.TicketOnsen SET IsCancel=1 WHERE BarCode='1000000001'");}assertThrows(IllegalStateException.class,()->client.sync(batch));
 }
 @Test void smileUsesActualIdentityForSerialAndRetriesWithoutChangingOldRows()throws Exception{
  String url=System.getenv("SQLSERVER_TEST_URL"),password=System.getenv("SQLSERVER_TEST_PASSWORD");
  try(var c=java.sql.DriverManager.getConnection(url,"sa",password);var st=c.createStatement()){
   st.execute("IF SCHEMA_ID('smile_rule_ci') IS NULL EXEC('CREATE SCHEMA smile_rule_ci')");
   st.execute("CREATE TABLE smile_rule_ci.TicketOnsen(SeqNo BIGINT IDENTITY(22924,1) PRIMARY KEY,BarCode VARCHAR(30) NOT NULL UNIQUE,Serial VARCHAR(30) NOT NULL UNIQUE,PkgCode VARCHAR(64) NOT NULL,FromDate DATETIME NOT NULL,ToDate DATETIME NOT NULL,IsWeekday BIT,IsChild BIT,IsCancel BIT,IsLoss BIT,Disabled BIT)");
  }
  var client=new SmileSqlClient(new SmileProperties(true,url,"sa",password,"smile_rule_ci","TicketOnsen",null,null,"FIELD_NAMES",false),Clock.systemUTC());var date=LocalDate.now();
  var codes=List.of(new SmileGateway.Code("new-1","1131000001",null,true),new SmileGateway.Code("new-2","1131000002",null,true));
  var batch=new SmileGateway.Batch("NEW-RULE","HK",date,date.plusYears(1),false,false,codes);
  var first=client.sync(batch);assertEquals("22924",first.getFirst().seqNo());assertEquals(first,client.sync(batch));
  try(var c=java.sql.DriverManager.getConnection(url,"sa",password);var st=c.createStatement();var rs=st.executeQuery("SELECT SeqNo,Serial FROM smile_rule_ci.TicketOnsen")){int count=0;while(rs.next()){assertEquals("VN"+String.format(java.util.Locale.ROOT,"%010d",rs.getLong(1)),rs.getString(2));count++;}assertEquals(2,count);}
  var conflicting=new SmileGateway.Batch("CONFLICT","OTHER",date,date.plusYears(1),false,false,List.of(new SmileGateway.Code("new-3","1131000003",null,true),codes.getFirst()));assertThrows(IllegalStateException.class,()->client.sync(conflicting));
  try(var c=java.sql.DriverManager.getConnection(url,"sa",password);var st=c.createStatement()){try(var rs=st.executeQuery("SELECT COUNT(*) FROM smile_rule_ci.TicketOnsen")){rs.next();assertEquals(2,rs.getInt(1));}st.execute("UPDATE smile_rule_ci.TicketOnsen SET Serial='LEGACY' WHERE BarCode='1131000001'");}
  assertThrows(IllegalStateException.class,()->client.sync(batch));
  try(var c=java.sql.DriverManager.getConnection(url,"sa",password);var st=c.createStatement();var rs=st.executeQuery("SELECT Serial FROM smile_rule_ci.TicketOnsen WHERE BarCode='1131000001'")){rs.next();assertEquals("LEGACY",rs.getString(1));}
 }
 @Autowired TicketEmailJobs emailJobs;
 @Test void emailOutboxPersistsAndQueriesOnSqlServer(){
  var j=new TicketEmailJob();j.bookingId="ci-legacy-order";j.recipient="qa@example.test";j.state="PENDING";j.createdAt=Instant.now();j.nextAttemptAt=j.createdAt.minusSeconds(1);emailJobs.saveAndFlush(j);
  assertTrue(emailJobs.due(Instant.now(),org.springframework.data.domain.PageRequest.of(0,10)).stream().anyMatch(row->row.bookingId.equals(j.bookingId)));
  assertEquals("qa@example.test",emailJobs.findById(j.bookingId).orElseThrow().recipient);emailJobs.deleteById(j.bookingId);
 }
}
