package vn.venusgiti.vticket;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.time.format.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.regex.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import vn.venusgiti.vticket.Domain.*;
import vn.venusgiti.vticket.VietinBankDomain.*;
import vn.venusgiti.vticket.VietinBankController.NotifyRequest;

@Service
@Transactional
public class VietinBankService {
 private final Bookings bookings;private final BookingService orders;private final VietinBankIntents intents;private final VietinBankReceipts receipts;
 private final CallbackLocks locks;private final VietinBankProperties properties;private final Clock clock;
 private static final Pattern REFERENCE=Pattern.compile("(?<![A-Za-z0-9])VTB[A-F0-9]{20}(?![A-Za-z0-9])");
 private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT);
 private final tools.jackson.databind.json.JsonMapper json=tools.jackson.databind.json.JsonMapper.builder().build();
 VietinBankService(Bookings b,BookingService o,VietinBankIntents i,VietinBankReceipts r,CallbackLocks l,VietinBankProperties p,Clock c){bookings=b;orders=o;intents=i;receipts=r;locks=l;properties=p;clock=c;}
 public record View(String orderId,String state,BigDecimal amount,String bankCode,String bankAccount,String accountName,String virtualAccount,String content,Instant expiresAt,String message){}
 public View initiate(String token){
  if(!properties.enabled())throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Chưa bật thanh toán VietinBank");
  var known=orders.getPublic(token);var b=bookings.lockId(known.id).orElseThrow();
  BookingService.require(b.status==Status.PENDING&&clock.instant().isBefore(b.expiresAt),"Đơn không còn thời gian thanh toán");
  BookingService.require(b.total.signum()>0&&b.total.compareTo(new BigDecimal("9999999999999"))<=0,"Số tiền không phù hợp QR chuyển khoản");
  BookingService.require(b.paymentMethod==null||"VIETINBANK".equals(b.paymentMethod),"Đơn đã chọn phương thức thanh toán khác. Hủy và tạo lại nếu cần đổi.");
  Intent intent=intents.findByBookingId(b.id).orElse(null);
  if(intent==null){intent=new Intent();intent.reference="VTB"+UUID.randomUUID().toString().replace("-","").substring(0,20).toUpperCase(Locale.ROOT);intent.bookingId=b.id;intent.providerId=properties.providerId();intent.receivingAccount=properties.receivingAccount();intent.accountName=properties.accountName();intent.amount=b.total;intent.createdAt=clock.instant();intent.expiresAt=b.expiresAt;intents.save(intent);orders.audit("vietinbank","VIETINBANK_CREATED",b.id);}
  b.paymentMethod="VIETINBANK";return view(intent,b);
 }
 @Transactional(readOnly=true) public View publicView(String token){return viewForBooking(orders.getPublic(token).id);}
 @Transactional(readOnly=true) public View viewForBooking(String bookingId){return intents.findByBookingId(bookingId).map(p->view(p,bookings.findById(bookingId).orElseThrow())).orElse(null);}
 private View view(Intent p,Booking b){String state=b.status==Status.PAID&&"VIETINBANK".equals(b.paymentMethod)?"PAID":b.status==Status.PENDING&&clock.instant().isBefore(p.expiresAt)?"READY":"CLOSED";if(!properties.enabled()&&"READY".equals(state))state="FAILED";return new View(p.reference,state,p.amount,"VietinBank",p.receivingAccount,p.accountName,null,p.reference,p.expiresAt,properties.enabled()?null:"Thanh toán VietinBank đang tạm dừng. Vui lòng liên hệ quầy.");}
 @Transactional(readOnly=true) public String qrPayload(String token){var b=orders.getPublic(token);var p=intents.findByBookingId(b.id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));BookingService.require("READY".equals(view(p,b).state()),"Đơn không còn chờ thanh toán");return BankTransferQr.generate("970415",p.receivingAccount,p.amount,p.reference);}
 public String receive(NotifyRequest in){
  locks.acquire();
  // msgId can change on retry; financial and routing fields must not.
  String hash=digest(json.writeValueAsString(Arrays.asList(in.providerId(),in.transId(),in.transTime(),in.transType(),in.custCode(),in.recvAcctId(),in.recvVirtualAcctId(),in.amount(),in.bankTransId(),in.remark(),in.currencyCode())));
  var prior=receipts.findByProviderIdAndTransId(in.providerId(),in.transId()).orElse(null);
  if(prior!=null){if(prior.payloadHash.equals(hash))return prior.responseCode;orders.audit("vietinbank","VIETINBANK_DUPLICATE_CONFLICT",prior.id);return "05";}
  var receipt=new Receipt();receipt.id=UUID.randomUUID().toString();receipt.providerId=in.providerId();receipt.transId=in.transId();receipt.msgId=in.msgId();receipt.payloadHash=hash;receipt.requestJson=json.writeValueAsString(in);receipt.amount=new BigDecimal(in.amount());receipt.receivedAt=clock.instant();receipt.state="REVIEW";
  try{receipt.transactionAt=LocalDateTime.parse(in.transTime(),TIME).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();}catch(DateTimeException ignored){}
  var refs=new LinkedHashSet<String>();Matcher match=REFERENCE.matcher(in.remark());while(match.find())refs.add(match.group());
  String code=in.custCode()==null?"":in.custCode();
  if(REFERENCE.matcher(code).matches())refs.add(code);
  Intent intent=refs.size()==1?intents.findById(refs.iterator().next()).orElse(null):null;
  if(intent!=null){receipt.intentReference=intent.reference;receipt.bookingId=intent.bookingId;}
  String reason=refs.size()>1?"AMBIGUOUS_REFERENCE":reason(in,receipt,intent);
  if(reason==null){var result=orders.tryBankPayment(intent.bookingId,"VTB:"+in.transId(),"VIETINBANK","vietinbank");if(result.applied())receipt.state="APPLIED";else reason=result.reason();}
  receipt.reason=reason;receipt.responseCode="APPLIED".equals(receipt.state)?"00":"UNKNOWN_ORDER".equals(reason)?"02":"03";
  receipts.save(receipt);orders.audit("vietinbank","APPLIED".equals(receipt.state)?"VIETINBANK_APPLIED":"VIETINBANK_REVIEW",receipt.id);return receipt.responseCode;
 }
 private String reason(NotifyRequest in,Receipt r,Intent p){
  // Numeric transaction types are not unambiguous credit/debit indicators in the supplied document.
  if(!properties.creditTypes().contains(in.transType()))return "UNCONFIRMED_CREDIT_TYPE";
  if(!"VND".equals(in.currencyCode()))return "WRONG_CURRENCY";
  if(p==null)return "UNKNOWN_ORDER";
  if(!p.providerId.equals(in.providerId()))return "WRONG_PROVIDER";
  if(!p.receivingAccount.equals(in.recvAcctId()))return "WRONG_ACCOUNT";
  if(r.amount.signum()<=0||r.amount.compareTo(p.amount)!=0)return "WRONG_AMOUNT";
  if(r.transactionAt==null||r.transactionAt.isAfter(clock.instant().plusSeconds(300))||r.transactionAt.isBefore(p.createdAt.minusSeconds(300)))return "INVALID_TRANSACTION_TIME";
  return null;
 }
 private static String digest(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
 public record ReceiptView(String id,String transactionId,String referenceNumber,String providerOrderId,String bookingId,String bankAccount,BigDecimal amount,Instant receivedAt,String state,String reason){}
 @Transactional(readOnly=true) public List<ReceiptView> receipts(){return receipts.findTop200ByOrderByReceivedAtDesc().stream().map(r->{var request=json.readTree(r.requestJson);return new ReceiptView(r.id,r.transId,request.path("bankTransId").asText(""),r.intentReference,r.bookingId,request.path("recvAcctId").asText(""),r.amount,r.receivedAt,r.state,r.reason);}).toList();}
}
