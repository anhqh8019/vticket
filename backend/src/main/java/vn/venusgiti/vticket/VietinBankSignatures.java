package vn.venusgiti.vticket;

import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.interfaces.RSAKey;
import java.security.spec.*;
import java.io.ByteArrayInputStream;
import java.util.Base64;

@Component
public class VietinBankSignatures {
 private final PublicKey bankKey;
 private final PrivateKey partnerKey;
 VietinBankSignatures(VietinBankProperties properties) {
  if(!properties.enabled()){bankKey=null;partnerKey=null;return;}
  try {
   byte[] publicBytes=read(properties.bankPublicKeyFile());
   String publicText=new String(publicBytes,StandardCharsets.US_ASCII);
   bankKey=publicText.contains("BEGIN PUBLIC KEY")
    ? KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(pem(publicText,"PUBLIC KEY")))
    : CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(publicBytes)).getPublicKey();
   byte[] privateBytes=read(properties.partnerPrivateKeyFile());
   String privateText=new String(privateBytes,StandardCharsets.US_ASCII);
   partnerKey=KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(
    privateText.contains("BEGIN PRIVATE KEY")?pem(privateText,"PRIVATE KEY"):privateBytes));
   if(!(bankKey instanceof RSAKey b)||b.getModulus().bitLength()<2048
     ||!(partnerKey instanceof RSAKey p)||p.getModulus().bitLength()<2048)
    throw new GeneralSecurityException("RSA keys must be at least 2048 bits");
   // Fail at startup if the signing key cannot actually sign.
   sign("startup");
  } catch(Exception e){throw new IllegalArgumentException("Không đọc được khóa VietinBank RSA >=2048 bit; khóa riêng phải ở dạng PKCS#8",e);}
 }
 private static byte[] read(String path)throws Exception {
  Path file=Path.of(path);if(Files.size(file)>65536)throw new IllegalArgumentException("Key file too large");return Files.readAllBytes(file);
 }
 private static byte[] pem(String value,String label){return Base64.getDecoder().decode(value.replace("-----BEGIN "+label+"-----","").replace("-----END "+label+"-----","").replaceAll("\\s", ""));}
 public boolean verify(String data,String encoded){
  if(bankKey==null||encoded==null)return false;
  try{Signature verifier=Signature.getInstance("SHA256withRSA");verifier.initVerify(bankKey);verifier.update(data.getBytes(StandardCharsets.UTF_8));return verifier.verify(Base64.getDecoder().decode(encoded));}
  catch(GeneralSecurityException|IllegalArgumentException e){return false;}
 }
 public String sign(String data){
  if(partnerKey==null)throw new IllegalStateException("VietinBank disabled");
  try{Signature signer=Signature.getInstance("SHA256withRSA");signer.initSign(partnerKey);signer.update(data.getBytes(StandardCharsets.UTF_8));return Base64.getEncoder().encodeToString(signer.sign());}
  catch(GeneralSecurityException e){throw new IllegalStateException("Cannot sign VietinBank response",e);}
 }
 static String concat(String... fields){StringBuilder out=new StringBuilder();for(String value:fields)if(value!=null)out.append(value);return out.toString();}
}
