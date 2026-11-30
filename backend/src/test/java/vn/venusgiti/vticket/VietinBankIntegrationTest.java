package vn.venusgiti.vticket;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import vn.venusgiti.vticket.Domain.*;
import vn.venusgiti.vticket.Requests.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:vietinbank;MODE=MSSQLServer;DB_CLOSE_DELAY=-1","app.seed-data=false"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class VietinBankIntegrationTest {
 @DynamicPropertySource static void config(DynamicPropertyRegistry registry){
  registry.add("app.vietinbank.enabled",()->true);registry.add("app.vietinbank.provider-id",()->"9111");
  registry.add("app.vietinbank.receiving-account",()->"116002680669");registry.add("app.vietinbank.account-name",()->"VENUSGITI");
  registry.add("app.vietinbank.credit-types",()->"C,2,3,COLLECTION");
  registry.add("app.vietinbank.bank-public-key-file",()->VietinBankTestKeys.BANK_FILE);registry.add("app.vietinbank.partner-private-key-file",()->VietinBankTestKeys.PARTNER_FILE);
 }
 @Autowired MockMvc mvc;@Autowired Products products;@Autowired InventoryService inventory;@Autowired BookingService orders;
 @Autowired Bookings bookings;@Autowired VietinBankIntents intents;@Autowired VietinBankReceipts receipts;@Autowired VietinBankService payments;@Autowired VietQrPaymentService vietqr;
 @Autowired PlatformTransactionManager manager;
 final tools.jackson.databind.json.JsonMapper json=tools.jackson.databind.json.JsonMapper.builder().build();
 Booking booking;String reference;
 @BeforeEach void setup(){
  var product=new Product();product.code="VB-"+UUID.randomUUID();product.name="Test VietinBank";product.price=BigDecimal.valueOf(100000);product.kind=Kind.TICKET;products.saveAndFlush(product);
  var day=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));inventory.createBatch(new BatchInput("VB-"+UUID.randomUUID().toString().substring(0,12).toUpperCase(Locale.ROOT),product.id,20,day,day.plusYears(1)),"test");
  booking=orders.create(new OrderInput("Khách","0901234567","",day,null,List.of(new LineInput(product.id,2))),Channel.COUNTER,"staff");
  reference=payments.initiate(booking.accessToken).orderId();
 }
 Map<String,String> request(){var in=new LinkedHashMap<String,String>();in.put("msgId",UUID.randomUUID().toString());in.put("providerId","9111");in.put("transId",UUID.randomUUID().toString());in.put("transTime",LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));in.put("transType","C");in.put("custCode",reference);in.put("recvAcctId","116002680669");in.put("amount","200000");in.put("remark","Thanh toán vé "+reference);in.put("currencyCode","VND");return in;}
 void sign(Map<String,String> in){in.put("signature",VietinBankTestKeys.sign(VietinBankSignatures.concat(in.get("transId"),in.get("transTime"),in.get("custCode"),in.get("amount"),in.get("bankTransId"),in.get("remark"))));}
 String send(Map<String,String> in)throws Exception {sign(in);return sendSigned(in,"/api/vietinbank/notify-bill");}
 String sendSigned(Map<String,String> in,String path)throws Exception {
  var result=mvc.perform(post(path).contentType("application/json").content(json.writeValueAsString(in))).andExpect(status().isOk()).andReturn();
  var response=json.readTree(result.getResponse().getContentAsString());String code=response.path("errorCode").asText();
  assertTrue(VietinBankTestKeys.verifyResponse(response.path("transId").asText()+code+response.path("errorDesc").asText(),response.path("signature").asText()));return code;
 }
 @Test void validPaymentIssuesOnceAndRetriesWithNewMsgIdAreIdempotent()throws Exception {
  assertEquals(reference,payments.initiate(booking.accessToken).orderId());var in=request();assertEquals("00",send(in));
  in.put("msgId",UUID.randomUUID().toString());assertEquals("00",send(in));
  assertEquals(Status.PAID,bookings.findById(booking.id).orElseThrow().status);assertEquals("VIETINBANK",bookings.findById(booking.id).orElseThrow().paymentMethod);assertEquals(2,orders.ticketList(booking.id).size());
  assertEquals("APPLIED",receipts.findByProviderIdAndTransId("9111",in.get("transId")).orElseThrow().state);
  mvc.perform(get("/api/public/orders/"+booking.accessToken)).andExpect(status().isOk()).andExpect(jsonPath("$.payment.state").value("PAID")).andExpect(jsonPath("$.payment.content").value(reference));
  assertEquals("PAID",payments.publicView(booking.accessToken).state());
 }
 @Test void publicInitiationNeedsCsrfAndLocalQrDecodesToTheStoredPayment()throws Exception {
  mvc.perform(post("/api/public/orders/"+booking.accessToken+"/vietinbank")).andExpect(status().isForbidden());
  mvc.perform(post("/api/public/orders/"+booking.accessToken+"/vietinbank").with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(reference));
  var image=mvc.perform(get("/api/public/orders/"+booking.accessToken+"/vietinbank/image")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsByteArray();
  var bitmap=new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(new com.google.zxing.client.j2se.BufferedImageLuminanceSource(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(image)))));
  assertEquals(payments.qrPayload(booking.accessToken),new com.google.zxing.MultiFormatReader().decode(bitmap).getText());
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->orders.cash(booking.id,"staff"));
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->vietqr.initiate(booking.accessToken));
 }
 @Test void badSignatureAndWrongProviderNeverCreateReceipts()throws Exception {
  long count=receipts.count();var in=request();sign(in);in.put("remark",in.get("remark")+" altered");assertEquals("01",sendSigned(in,"/api/vietinbank/notify-bill"));
  in=request();in.put("providerId","OTHER");assertEquals("02",send(in));assertEquals(count,receipts.count());assertEquals(Status.PENDING,bookings.findById(booking.id).orElseThrow().status);
 }
 @Test void duplicateTransIdWithDifferentFinancialDataIsRejected()throws Exception {
  var in=request();assertEquals("00",send(in));in.put("amount","300000");assertEquals("05",send(in));assertEquals(2,orders.ticketList(booking.id).size());
 }
 @Test void mismatchCurrencyAccountAmountDirectionAndDateStayInReview()throws Exception {
  var changes=List.of(Map.of("amount","199999"),Map.of("recvAcctId","OTHER"),Map.of("currencyCode","USD"),Map.of("transType","D"),Map.of("transType","O"),Map.of("transTime","20261301120000"),Map.of("transTime","20200101120000"));
  for(var change:changes){var in=request();in.putAll(change);assertEquals("03",send(in));var stored=receipts.findByProviderIdAndTransId("9111",in.get("transId")).orElseThrow();assertEquals("REVIEW",stored.state);assertNotNull(stored.reason);assertEquals("03",send(in));}
  assertEquals(Status.PENDING,bookings.findById(booking.id).orElseThrow().status);assertTrue(orders.ticketList(booking.id).isEmpty());
 }
 @Test void unknownAndAmbiguousReferencesAreNotMatchedBySubstring()throws Exception {
  var unknown=request();unknown.put("custCode",null);unknown.put("remark","xx"+reference+"xx");assertEquals("02",send(unknown));
  var ambiguous=request();ambiguous.put("remark",reference+" VTB0123456789ABCDEF0123");assertEquals("03",send(ambiguous));
  var valid=request();valid.put("custCode",null);assertEquals("00",send(valid));
 }
 @Test void configuredCollectionTypeAndMissingOptionalFieldsWorkViaDocumentedAlias()throws Exception {
  var in=request();in.put("transType","COLLECTION");in.put("custCode",null);in.put("bankTransId",null);in.put("sendBankId","01202001");sign(in);
  assertEquals("00",sendSigned(in,"/partner-server/api/v1/notify-bill"));
 }
 @Test void cancelledAndExpiredOrdersNeverIssueTickets()throws Exception {
  orders.cancel(booking.id,"test",false);var in=request();assertEquals("03",send(in));assertEquals("ORDER_NOT_PENDING",receipts.findByProviderIdAndTransId("9111",in.get("transId")).orElseThrow().reason);assertTrue(orders.ticketList(booking.id).isEmpty());
 }
 @Test void expiredReservationIsRecordedForReconciliation()throws Exception {
  new TransactionTemplate(manager).executeWithoutResult(s->bookings.lockId(booking.id).orElseThrow().expiresAt=Instant.now().minusSeconds(1));
  var in=request();assertEquals("03",send(in));assertEquals("ORDER_EXPIRED",receipts.findByProviderIdAndTransId("9111",in.get("transId")).orElseThrow().reason);assertTrue(orders.ticketList(booking.id).isEmpty());
 }
 @Test void secondTransferForSameOrderIsReviewAndConcurrentDuplicateOnlyIssuesOnce()throws Exception {
  var in=request();try(var pool=Executors.newFixedThreadPool(2)){var start=new CountDownLatch(1);var a=pool.submit(()->{start.await();return send(new LinkedHashMap<>(in));});var b=pool.submit(()->{start.await();return send(new LinkedHashMap<>(in));});start.countDown();assertEquals("00",a.get(20,TimeUnit.SECONDS));assertEquals("00",b.get(20,TimeUnit.SECONDS));}
  assertEquals(2,orders.ticketList(booking.id).size());var other=request();assertEquals("03",send(other));assertEquals("ORDER_NOT_PENDING",receipts.findByProviderIdAndTransId("9111",other.get("transId")).orElseThrow().reason);
 }
 @Test void validationErrorsHaveSignedBankResponsesAndReceiptsRequireAdmin()throws Exception {
  var in=request();in.put("amount","1.50");assertEquals("99",send(in));
  mvc.perform(post("/api/vietinbank/notify-bill").contentType("application/json").content("{broken")).andExpect(status().isOk()).andExpect(jsonPath("$.errorCode").value("99"));
  mvc.perform(get("/api/admin/vietinbank/receipts")).andExpect(status().isUnauthorized());
  mvc.perform(get("/api/admin/vietinbank/receipts").with(httpBasic("staff","demo-staff-change-me"))).andExpect(status().isForbidden());
  mvc.perform(get("/api/admin/vietinbank/receipts").with(httpBasic("admin","demo-admin-change-me"))).andExpect(status().isOk());
 }
}
