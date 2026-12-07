package securitytest;

import com.knowflow.common.response.ApiResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only probe endpoints. They live outside com.knowflow so component scanning
 * does not accidentally expose them in the production application.
 */
@RestController
@RequestMapping("/api/v1/test")
public class SecurityProbeController {

    @GetMapping("/protected")
    public ApiResponse<String> protectedEndpoint() {
        return ApiResponse.success("ok");
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin")
    public ApiResponse<String> adminEndpoint() {
        return ApiResponse.success("admin");
    }
}
