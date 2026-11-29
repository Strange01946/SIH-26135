package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.dto.registration.OnboardingApplicationResponse;
import in.gov.sih.sih26135.dto.registration.ProvisionAssessorRequest;
import in.gov.sih.sih26135.dto.registration.ProvisionGovernmentAdminRequest;
import in.gov.sih.sih26135.dto.response.UserResponse;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;

public interface OnboardingAdminService {

  String REVIEW_ACCESS = "hasAnyAuthority('user.manage', 'ROLE_super_admin', 'ROLE_government_admin', "
      + "'ROLE_state_admin', 'ROLE_district_officer')";
  String VIEW_ACCESS = REVIEW_ACCESS + " or hasAuthority('ROLE_government_officer')";
  String SCOPED_PROVISIONED_DIRECTORY = "hasAnyAuthority('ROLE_state_admin', 'ROLE_district_officer')";
  String ASSESSOR_PROVISIONING = "hasAuthority('ROLE_super_admin') or " + SCOPED_PROVISIONED_DIRECTORY;
  String OFFICER_PROVISIONING = "hasAnyAuthority('ROLE_super_admin', 'ROLE_state_admin')";

  @PreAuthorize(VIEW_ACCESS)
  List<OnboardingApplicationResponse> getApplications(String status);

  @PreAuthorize(VIEW_ACCESS)
  OnboardingApplicationResponse getApplicationById(Long id);

  @PreAuthorize(REVIEW_ACCESS)
  OnboardingApplicationResponse approveApplication(Long id, Long reviewerUserId);

  @PreAuthorize(REVIEW_ACCESS)
  OnboardingApplicationResponse rejectApplication(Long id, String reason, Long reviewerUserId);

  @PreAuthorize(ASSESSOR_PROVISIONING)
  UserResponse provisionAssessor(ProvisionAssessorRequest request);

  @PreAuthorize(OFFICER_PROVISIONING)
  UserResponse provisionGovernmentAdmin(ProvisionGovernmentAdminRequest request);

  @PreAuthorize(SCOPED_PROVISIONED_DIRECTORY)
  List<UserResponse> getProvisionedAccounts();
}
