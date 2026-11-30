package vn.venusgiti.vticket;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.util.*;

class BankTransferQrTest {
 @Test void qrContainsAccountAmountAndPurposeAndValidCrc(){
  assertEquals(0x29B1,BankTransferQr.crc("123456789")); // Standard CCITT-FALSE check value.
  // NAPAS QR Switching 1.5.2, Part IV section 6.3.1 (published static IBFT vector).
  assertEquals(0xF4E5,BankTransferQr.crc("00020101021138570010A00000072701270006970403011200110123456780208QRIBFTTA53037045802VN6304"));
  String qr=BankTransferQr.generate("970415","00116002680669",new BigDecimal("875800"),"VTB0123456789ABCDEF0123");
  var fields=decode(qr);assertEquals("01",fields.get("00"));assertEquals("12",fields.get("01"));assertEquals("704",fields.get("53"));assertEquals("875800",fields.get("54"));assertEquals("VN",fields.get("58"));
  var account=decode(fields.get("38"));assertEquals("A000000727",account.get("00"));assertEquals("QRIBFTTA",account.get("02"));
  assertEquals(Map.of("00","970415","01","00116002680669"),decode(account.get("01")));
  assertEquals("VTB0123456789ABCDEF0123",decode(fields.get("62")).get("08"));
  assertEquals(String.format(Locale.ROOT,"%04X",BankTransferQr.crc(qr.substring(0,qr.length()-4))),fields.get("63"));
 }
 @Test void refusesTruncationFractionalOrInvalidAmountsAndInjectedFields(){
  for(BigDecimal amount:List.of(BigDecimal.ZERO,new BigDecimal("-1"),new BigDecimal("1.5"),new BigDecimal("10000000000000")))assertThrows(IllegalArgumentException.class,()->BankTransferQr.generate("970415","123",amount,"ABC"));
  assertThrows(IllegalArgumentException.class,()->BankTransferQr.generate("970415","12345678901234567890",BigDecimal.TEN,"ABC"));
  assertThrows(IllegalArgumentException.class,()->BankTransferQr.generate("970415","123",BigDecimal.TEN,"ABC 6304"));
 }
 private static Map<String,String> decode(String tlv){var out=new LinkedHashMap<String,String>();for(int i=0;i<tlv.length();){String id=tlv.substring(i,i+2);int len=Integer.parseInt(tlv.substring(i+2,i+4));out.put(id,tlv.substring(i+4,i+4+len));i+=4+len;}return out;}
}
