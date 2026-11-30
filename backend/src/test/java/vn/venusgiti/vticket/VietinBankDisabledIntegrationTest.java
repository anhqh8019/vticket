package vn.venusgiti.vticket;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:vietinbankdisabled;MODE=MSSQLServer;DB_CLOSE_DELAY=-1","app.seed-data=false","app.vietinbank.enabled=false"})
@ActiveProfiles("demo") @AutoConfigureMockMvc
class VietinBankDisabledIntegrationTest {
 @Autowired MockMvc mvc;
 @Test void disabledCallbackDoesNotRequestStaffLoginOrCsrfOrAcknowledgePayment()throws Exception{
  mvc.perform(post("/api/vietinbank/notify-bill").contentType("application/json").content("{}")).andExpect(status().isServiceUnavailable());
  mvc.perform(get("/api/public/config")).andExpect(status().isOk()).andExpect(jsonPath("$.vietinbankEnabled").value(false));
 }
}
