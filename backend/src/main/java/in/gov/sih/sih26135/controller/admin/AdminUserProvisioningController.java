package in.gov.sih.sih26135.controller.admin;

import in.gov.sih.sih26135.dto.registration.ProvisionAssessorRequest;
import in.gov.sih.sih26135.dto.registration.ProvisionGovernmentAdminRequest;
import in.gov.sih.sih26135.dto.response.UserResponse;
import in.gov.sih.sih26135.response.ApiResponse;
import in.gov.sih.sih26135.service.OnboardingAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin User Provisioning", description = "Provision State Admins, District Officers, and Assessors within the caller’s permissions")
@Validated
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserProvisioningController {

  private final OnboardingAdminService onboardingAdminService;

  public AdminUserProvisioningController(OnboardingAdminService onboardingAdminService) {
    this.onboardingAdminService = onboardingAdminService;
  }

  @Operation(summary = "Provision Assessor", description = "Provision an Assessor user account with assessment management authorities")
  @PostMapping("/provision-assessor")
  @PreAuthorize(OnboardingAdminService.ASSESSOR_PROVISIONING)
  public ResponseEntity<ApiResponse<UserResponse>> provisionAssessor(
      @Valid @RequestBody ProvisionAssessorRequest request,
      HttpServletRequest httpRequest) {
    UserResponse response = onboardingAdminService.provisionAssessor(request);
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiResponse.success("Assessor account provisioned successfully", response, httpRequest.getRequestURI()));
  }

  @Operation(summary = "Provision State Admin or District Officer")
  @PostMapping("/provision-government-admin")
  @PreAuthorize(OnboardingAdminService.OFFICER_PROVISIONING)
  public ResponseEntity<ApiResponse<UserResponse>> provisionGovernmentAdmin(
      @Valid @RequestBody ProvisionGovernmentAdminRequest request,
      HttpServletRequest httpRequest) {
    UserResponse response = onboardingAdminService.provisionGovernmentAdmin(request);
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiResponse.success("Government administrative account provisioned successfully", response, httpRequest.getRequestURI()));
  }

  @GetMapping("/provisioned")
  @PreAuthorize(OnboardingAdminService.SCOPED_PROVISIONED_DIRECTORY)
  public ResponseEntity<ApiResponse<List<UserResponse>>> getProvisionedAccounts() {
    return ResponseEntity.ok(ApiResponse.ok(onboardingAdminService.getProvisionedAccounts()));
  }
}
