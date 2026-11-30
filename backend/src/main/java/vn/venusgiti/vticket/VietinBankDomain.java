package vn.venusgiti.vticket;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

public final class VietinBankDomain {
 private VietinBankDomain(){}
 @Entity(name="VietinBankIntent") @Table(name="vietinbank_intents")
 public static class Intent {
  @Id @Column(length=23) public String reference;
  @Column(nullable=false,unique=true,length=36) public String bookingId;
  @Column(nullable=false,length=5) public String providerId;
  @Column(nullable=false,length=20) public String receivingAccount;
  @Column(nullable=false,length=150) public String accountName;
  @Column(nullable=false,precision=18,scale=0) public BigDecimal amount;
  @Column(nullable=false) public Instant createdAt;
  @Column(nullable=false) public Instant expiresAt;
 }
 @Entity(name="VietinBankReceipt") @Table(name="vietinbank_receipts",uniqueConstraints=@UniqueConstraint(columnNames={"provider_id","trans_id"}))
 public static class Receipt {
  @Id @Column(length=36) public String id;
  @Column(nullable=false,length=5) public String providerId;
  @Column(nullable=false,length=50) public String transId;
  @Column(nullable=false,length=50) public String msgId;
  @Column(nullable=false,length=64) public String payloadHash;
  @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.NVARCHAR) @Column(nullable=false,length=10000,columnDefinition="nvarchar") public String requestJson;
  @Column(length=23) public String intentReference;
  @Column(length=36) public String bookingId;
  @Column(nullable=false,precision=18,scale=0) public BigDecimal amount;
  public Instant transactionAt;
  @Column(nullable=false) public Instant receivedAt;
  @Column(nullable=false,length=16) public String state;
  @Column(length=64) public String reason;
  @Column(nullable=false,length=5) public String responseCode;
 }
}
