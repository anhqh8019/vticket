package vn.venusgiti.vticket;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import java.time.LocalDate;
@RestController @RequestMapping("/api")
public class AgencyController {
 private final AgencyService agency;
 AgencyController(AgencyService agency){this.agency=agency;}
 @GetMapping("/staff/agency/lots") public Object list(){return agency.list();}
 @PostMapping("/admin/agency/lots") public Object create(@Valid @RequestBody AgencyService.Create in,Authentication a){return agency.create(in,a.getName());}
 @PutMapping("/admin/agency/lots/{id}/active") public Object active(@PathVariable String id,@Valid @RequestBody Requests.BatchActiveInput in,Authentication a){return agency.active(id,in.active(),a.getName());}
 @PostMapping("/staff/agency/lots/{id}/issue") public Object issue(@PathVariable String id,@Valid @RequestBody AgencyService.IssueInput in,Authentication a){return agency.issue(id,in,a.getName());}
 @GetMapping("/staff/agency/report") public Object report(@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="") String batchId,@RequestParam(defaultValue="0") int page){return agency.report(from,to,batchId,page);}
 @GetMapping(value="/staff/agency/report/export",produces="text/csv;charset=UTF-8") public ResponseEntity<String> csv(@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(defaultValue="") String batchId){return ResponseEntity.ok().header("Cache-Control","no-store").header("Content-Disposition","attachment; filename=agency-"+from+"-"+to+".csv").body(agency.csv(from,to,batchId));}
}
