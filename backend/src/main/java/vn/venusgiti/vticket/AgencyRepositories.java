package vn.venusgiti.vticket;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
interface AgencyLots extends JpaRepository<AgencyDomain.Lot,String> {
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from AgencyLot a where a.batchId=:id") Optional<AgencyDomain.Lot> lockId(@Param("id") String id);
}
interface AgencyIssues extends JpaRepository<AgencyDomain.Issue,String> {}
