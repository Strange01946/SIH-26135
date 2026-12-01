package in.gov.sih.sih26135.dto.registration;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public class RegisterTraineeRequest extends VerifiedRegistrationRequest {

  @NotBlank(message = "Username is required")
  @Size(min = 3, max = 80, message = "Username must be between 3 and 80 characters")
  private String username;

  @NotBlank(message = "Email is required")
  @Email(message = "Email must be a valid email address")
  @Size(max = 255, message = "Email cannot exceed 255 characters")
  private String email;

  @NotBlank(message = "Password is required")
  @Size(min = 8, max = 100, message = "Password must be at least 8 characters")
  private String password;

  @NotBlank(message = "First name is required")
  @Size(max = 80, message = "First name cannot exceed 80 characters")
  private String firstName;

  @Size(max = 80)
  private String middleName;

  @Size(max = 80)
  private String lastName;

  @PastOrPresent(message = "Date of birth cannot be in the future")
  private LocalDate dateOfBirth;

  @NotNull(message = "Gender is required")
  @Positive
  private Long genderId;

  @Size(max = 15)
  private String phone;

  @NotNull(message = "State is required")
  private Long stateId;

  @NotNull(message = "District is required")
  private Long districtId;

  @Size(max = 200)
  private String addressLine1;

  @Size(max = 200)
  private String addressLine2;

  @NotBlank(message = "PIN code is required")
  @Pattern(regexp = "^[1-9][0-9]{5}$", message = "Enter a valid six-digit PIN code")
  private String pincode;

  @NotNull(message = "Education level is required")
  @Positive(message = "Select a valid education level")
  private Long educationLevelId;

  @NotNull(message = "Current employment status is required")
  @Positive(message = "Select a valid current employment status")
  private Long currentEmploymentStatusId;

  @NotNull(message = "Core data processing consent is required")
  @AssertTrue(message = "Core data processing consent is required")
  private Boolean dataProcessingConsent;

  public Boolean getDataProcessingConsent() {
    return dataProcessingConsent;
  }

  public void setDataProcessingConsent(Boolean dataProcessingConsent) {
    this.dataProcessingConsent = dataProcessingConsent;
  }

  public RegisterTraineeRequest() {
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(String username) {
    this.username = username;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(String password) {
    this.password = password;
  }

  public String getFirstName() {
    return firstName;
  }

  public void setFirstName(String firstName) {
    this.firstName = firstName;
  }

  public String getMiddleName() {
    return middleName;
  }

  public void setMiddleName(String middleName) {
    this.middleName = middleName;
  }

  public String getLastName() {
    return lastName;
  }

  public void setLastName(String lastName) {
    this.lastName = lastName;
  }

  public LocalDate getDateOfBirth() {
    return dateOfBirth;
  }

  public void setDateOfBirth(LocalDate dateOfBirth) {
    this.dateOfBirth = dateOfBirth;
  }

  public Long getGenderId() {
    return genderId;
  }

  public void setGenderId(Long genderId) {
    this.genderId = genderId;
  }

  public String getPhone() {
    return phone;
  }

  public void setPhone(String phone) {
    this.phone = phone;
  }

  public Long getStateId() {
    return stateId;
  }

  public void setStateId(Long stateId) {
    this.stateId = stateId;
  }

  public Long getDistrictId() {
    return districtId;
  }

  public void setDistrictId(Long districtId) {
    this.districtId = districtId;
  }

  public String getAddressLine1() {
    return addressLine1;
  }

  public void setAddressLine1(String addressLine1) {
    this.addressLine1 = addressLine1;
  }

  public String getAddressLine2() {
    return addressLine2;
  }

  public void setAddressLine2(String addressLine2) {
    this.addressLine2 = addressLine2;
  }

  public String getPincode() {
    return pincode;
  }

  public void setPincode(String pincode) {
    this.pincode = pincode;
  }

  public Long getEducationLevelId() {
    return educationLevelId;
  }

  public void setEducationLevelId(Long educationLevelId) {
    this.educationLevelId = educationLevelId;
  }

  public Long getCurrentEmploymentStatusId() {
    return currentEmploymentStatusId;
  }

  public void setCurrentEmploymentStatusId(Long currentEmploymentStatusId) {
    this.currentEmploymentStatusId = currentEmploymentStatusId;
  }
}
