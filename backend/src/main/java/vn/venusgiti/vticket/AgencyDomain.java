package vn.venusgiti.vticket;
import jakarta.persistence.*;
import java.time.Instant;
public final class AgencyDomain {
 private AgencyDomain(){}
 @Entity(name="AgencyLot") @Table(name="agency_lots")
 public static class Lot {
  @Id @Column(length=36) public String batchId;
  @Column(nullable=false,unique=true,length=36) public String bookingId;
  @Column(nullable=false,length=150) public String company;
  @Column(nullable=false,length=20) public String phone;
 }
 @Entity(name="AgencyIssue") @Table(name="agency_issues")
 public static class Issue {
  @Id @Column(length=36) public String id;
  @Column(nullable=false,length=36) public String batchId;
  @Column(nullable=false,unique=true,length=36) public String bookingId;
  @Column(nullable=false) public int quantity;
  @Column(nullable=false,length=150) public String guestName;
  @Column(length=500) public String note;
  @Column(nullable=false,length=100) public String createdBy;
  @Column(nullable=false) public Instant createdAt;
 }
}
