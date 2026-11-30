package vn.venusgiti.vticket;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Base64;

final class VietinBankTestKeys {
 static final KeyPair BANK=pair(),PARTNER=pair();
 static final Path DIRECTORY=directory();
 static final String BANK_FILE=write("bank.pem",pem("PUBLIC KEY",BANK.getPublic().getEncoded()));
 static final String PARTNER_FILE=write("partner.pem",pem("PRIVATE KEY",PARTNER.getPrivate().getEncoded()));
 static KeyPair pair(){try{var generator=KeyPairGenerator.getInstance("RSA");generator.initialize(2048);return generator.generateKeyPair();}catch(Exception e){throw new IllegalStateException(e);}}
 static Path directory(){try{var path=Files.createTempDirectory("vticket-bank-test-");path.toFile().deleteOnExit();return path;}catch(Exception e){throw new IllegalStateException(e);}}
 static String write(String name,String text){try{var file=DIRECTORY.resolve(name);Files.writeString(file,text);file.toFile().deleteOnExit();return file.toString();}catch(Exception e){throw new IllegalStateException(e);}}
 static String pem(String label,byte[] bytes){return "-----BEGIN "+label+"-----\n"+Base64.getMimeEncoder(64,new byte[]{'\n'}).encodeToString(bytes)+"\n-----END "+label+"-----\n";}
 static String sign(String data){try{var s=Signature.getInstance("SHA256withRSA");s.initSign(BANK.getPrivate());s.update(data.getBytes(StandardCharsets.UTF_8));return Base64.getEncoder().encodeToString(s.sign());}catch(Exception e){throw new IllegalStateException(e);}}
 static boolean verifyResponse(String data,String encoded){try{var s=Signature.getInstance("SHA256withRSA");s.initVerify(PARTNER.getPublic());s.update(data.getBytes(StandardCharsets.UTF_8));return s.verify(Base64.getDecoder().decode(encoded));}catch(Exception e){throw new IllegalStateException(e);}}
 static VietinBankProperties properties(){return new VietinBankProperties(true,"9111","116002680669","VENUSGITI",java.util.Set.of("C","2","3","COLLECTION"),BANK_FILE,PARTNER_FILE);}
}
