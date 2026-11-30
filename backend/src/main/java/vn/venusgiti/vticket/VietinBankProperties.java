package vn.venusgiti.vticket;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.vietinbank")
public record VietinBankProperties(boolean enabled, String providerId, String receivingAccount,
 String accountName, java.util.Set<String> creditTypes, String bankPublicKeyFile, String partnerPrivateKeyFile) {
 public VietinBankProperties {
  creditTypes=creditTypes==null?java.util.Set.of("C"):java.util.Set.copyOf(creditTypes);
  if(!java.util.Set.of("C","1","2","3","COLLECTION").containsAll(creditTypes)||creditTypes.isEmpty())throw new IllegalArgumentException("VIETINBANK_CREDIT_TYPES không hợp lệ");
  if(enabled && (providerId==null || !providerId.matches("[A-Za-z0-9]{1,5}")
    || receivingAccount==null || !receivingAccount.matches("[0-9]{1,19}")
    || accountName==null || accountName.isBlank() || accountName.length()>150
    || bankPublicKeyFile==null || bankPublicKeyFile.isBlank()
    || partnerPrivateKeyFile==null || partnerPrivateKeyFile.isBlank()))
   throw new IllegalArgumentException("Cần cấu hình VIETINBANK_PROVIDER_ID, RECEIVING_ACCOUNT, ACCOUNT_NAME, BANK_PUBLIC_KEY_FILE và PARTNER_PRIVATE_KEY_FILE");
 }
}
