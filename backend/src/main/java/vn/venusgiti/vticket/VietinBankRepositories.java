package vn.venusgiti.vticket;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
import vn.venusgiti.vticket.VietinBankDomain.*;
interface VietinBankIntents extends JpaRepository<Intent,String> {
 Optional<Intent> findByBookingId(String id);
}
interface VietinBankReceipts extends JpaRepository<Receipt,String> {
 Optional<Receipt> findByProviderIdAndTransId(String provider,String id);
 List<Receipt> findTop200ByOrderByReceivedAtDesc();
}
