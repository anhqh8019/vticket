package vn.venusgiti.vticket;

import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import vn.venusgiti.vticket.VietinBankDomain.*;
import java.util.List;
import com.google.zxing.*;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import java.io.ByteArrayOutputStream;

@RestController
public class VietinBankController {
 private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(VietinBankController.class);
 private final VietinBankProperties properties;
 private final VietinBankSignatures signatures;
 private final VietinBankService payments;
 VietinBankController(VietinBankProperties p,VietinBankSignatures s,VietinBankService service){properties=p;signatures=s;payments=service;}
 @PostMapping({"/api/vietinbank/notify-bill","/partner-server/api/v1/notify-bill"})
 public ResponseEntity<?> notifyBill(@Valid @RequestBody NotifyRequest in){
  if(!properties.enabled())return ResponseEntity.status(503).body(java.util.Map.of("message","VIETINBANK_DISABLED"));
  if(!signatures.verify(in.signData(),in.signature()))return response(in.transId(),in.providerId(),"01");
  if(!properties.providerId().equals(in.providerId()))return response(in.transId(),in.providerId(),"02");
  try{return response(in.transId(),in.providerId(),payments.receive(in));}
  catch(RuntimeException e){
   // A failed transaction is rolled back. Return a signed, retryable bank error without exposing internals.
   LOG.warn("VietinBank callback transaction rolled back: {}",e.getClass().getSimpleName());
   return response(in.transId(),in.providerId(),"99");
  }
 }
 @PostMapping("/api/public/orders/{token}/vietinbank")
 public VietinBankService.View initiate(@PathVariable String token){return payments.initiate(token);}
 @GetMapping("/api/public/orders/{token}/vietinbank")
 public VietinBankService.View view(@PathVariable String token){return payments.publicView(token);}
 @GetMapping(value="/api/public/orders/{token}/vietinbank/image",produces=MediaType.IMAGE_PNG_VALUE)
 public ResponseEntity<byte[]> image(@PathVariable String token)throws Exception {
  String payload=payments.qrPayload(token);var matrix=new MultiFormatWriter().encode(payload,BarcodeFormat.QR_CODE,380,380);
  var output=new ByteArrayOutputStream();MatrixToImageWriter.writeToStream(matrix,"PNG",output);
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(output.toByteArray());
 }
 @GetMapping("/api/admin/vietinbank/receipts") public List<VietinBankService.ReceiptView> receipts(){return payments.receipts();}
 @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class})
 public ResponseEntity<?> invalid(Exception error){
  if(!properties.enabled())return ResponseEntity.status(503).body(java.util.Map.of("message","VIETINBANK_DISABLED"));
  NotifyRequest request=error instanceof MethodArgumentNotValidException v&&v.getBindingResult().getTarget() instanceof NotifyRequest r?r:null;
  return response(request==null?"":safe(request.transId(),50),request==null?properties.providerId():safe(request.providerId(),5),"99");
 }
 private static String safe(String value,int max){return value==null?"":value.substring(0,Math.min(max,value.length()));}
 private ResponseEntity<NotifyResponse> response(String transId,String providerId,String code){
  String desc=switch(code){case "00"->"Thanh cong";case "01"->"Khong xac nhan duoc chu ky so";case "02"->"Ma KH/Hoa don khong ton tai";case "03"->"Loi xay ra khi gach no/tang suc mua";case "05"->"Trung giao dich (transid)";default->"Loi khong xac dinh";};
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new NotifyResponse(transId,providerId,code,desc,signatures.sign(VietinBankSignatures.concat(transId,code,desc))));
 }
 public record NotifyResponse(String transId,String providerId,String errorCode,String errorDesc,String signature){}
 @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
 public record NotifyRequest(
  @NotBlank @Size(max=50) String msgId,
  @NotBlank @Size(max=5) String providerId,
  @NotBlank @Size(max=50) String transId,
  @NotNull @Pattern(regexp="[0-9]{14}") String transTime,
  @NotBlank @Size(max=20) String transType,
  @Size(max=30) String custCode,
  @Size(max=8) String sendBankId,
  @Size(max=8) String sendBranchId,
  @Size(max=20) String sendAcctId,
  @Size(max=200) String sendAcctName,
  @Size(max=20) String recvAcctId,
  @Size(max=20) String recvAcctName,
  @Size(max=25) String recvVirtualAcctId,
  @Size(max=25) String recvVirtualAcctName,
  @NotNull @Pattern(regexp="[0-9]{1,15}") String amount,
  @Size(max=30) String bankTransId,
  @NotBlank @Size(max=200) String remark,
  @NotBlank @Size(max=5) String currencyCode,
  @NotBlank @Size(max=4000) String signature) {
  public String signData(){return VietinBankSignatures.concat(transId,transTime,custCode,amount,bankTransId,remark);}
 }
}
