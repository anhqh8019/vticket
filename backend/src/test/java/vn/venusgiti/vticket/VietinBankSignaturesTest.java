package vn.venusgiti.vticket;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.Set;

class VietinBankSignaturesTest {
 @Test void exactUtf8FieldsIncludingSpacesAndNullsAreSigned(){
  var signatures=new VietinBankSignatures(VietinBankTestKeys.properties());
  String data=VietinBankSignatures.concat("501690869","20240201140634",null,"875800",null," CT ĐẾN: khách hàng ");
  assertEquals("50169086920240201140634875800 CT ĐẾN: khách hàng ",data);
  var signed=VietinBankTestKeys.sign(data);assertTrue(signatures.verify(data,signed));
  assertFalse(signatures.verify(data.strip(),signed));assertFalse(signatures.verify(data+"1",signed));
  assertFalse(signatures.verify(data,"!!!"));assertFalse(signatures.verify(data,null));
  assertTrue(VietinBankTestKeys.verifyResponse("50169086900Thanh cong",signatures.sign("50169086900Thanh cong")));
 }
 @Test void disabledDoesNotReadFilesAndEnabledBadKeyFailsStartup(){
  var disabled=new VietinBankSignatures(new VietinBankProperties(false,null,null,null,null,null,null));assertFalse(disabled.verify("x","x"));
  assertThrows(IllegalArgumentException.class,()->new VietinBankSignatures(new VietinBankProperties(true,"9111","123","TEST",Set.of("C"),"/missing-bank.cer",VietinBankTestKeys.PARTNER_FILE)));
  assertThrows(IllegalArgumentException.class,()->new VietinBankProperties(true,"9111","123","TEST",Set.of("D"),"x","y"));
 }
}
