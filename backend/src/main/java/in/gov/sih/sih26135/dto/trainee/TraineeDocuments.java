package in.gov.sih.sih26135.dto.trainee;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

public final class TraineeDocuments {
  private TraineeDocuments() {}

  @Schema(name = "TraineeDocumentType")
  public enum Type {
    AADHAAR("Masked Aadhaar"), PASSPORT("Passport"), VOTER_ID("Voter ID"), DRIVING_LICENSE("Driving licence"),
    PAN("PAN card"), BANK_CREDIT("Masked salary credit proof"), PF("Provident Fund proof (PF)"), PAYSLIP("Payslips"),
    TRAINING_ENROLLMENT_LETTER("Training enrollment letter"), TRAINING_ID_CARD("Training ID card"),
    BUSINESS_REGISTRATION_CERTIFICATE("Business registration certificate"), BUSINESS_INCOME_PROOF("Recent business income proof"),
    APPRENTICESHIP_AGREEMENT("Apprenticeship agreement"), APPRENTICESHIP_CONTRACT("Apprenticeship contract"),
    ADMISSION_LETTER("Current admission letter"), STUDENT_ID_CARD("Valid student ID card"), MARKSHEET("Marksheet");

    private final String label;
    Type(String label) { this.label = label; }
    public String label() { return label; }
  }

  @Schema(name = "TraineeIdentityProof")
  public enum IdentityProof {
    AADHAAR, PASSPORT, VOTER_ID, DRIVING_LICENSE;

    public Type type() { return Type.valueOf(name()); }
  }

  @Schema(name = "TraineeDocumentChecklistSlot")
  public enum Slot {
    IDENTITY("Identity proof", Type.AADHAAR, Type.PASSPORT, Type.VOTER_ID, Type.DRIVING_LICENSE), PAN("PAN card", Type.PAN),
    TRAINING_PROOF("Training proof", Type.TRAINING_ENROLLMENT_LETTER, Type.TRAINING_ID_CARD),
    PAYSLIP("Payslips", Type.PAYSLIP), BANK_CREDIT("Masked salary credit proof", Type.BANK_CREDIT),
    BUSINESS_PROOF("Self-employment proof", Type.BUSINESS_REGISTRATION_CERTIFICATE, Type.BUSINESS_INCOME_PROOF),
    APPRENTICESHIP_PROOF("Apprenticeship proof", Type.APPRENTICESHIP_AGREEMENT, Type.APPRENTICESHIP_CONTRACT),
    STUDENT_PROOF("Current education proof", Type.ADMISSION_LETTER, Type.STUDENT_ID_CARD), PF("Provident Fund proof (PF)", Type.PF),
    CLASS_10("Class 10 marksheet", Type.MARKSHEET), CLASS_12("Class 12 marksheet", Type.MARKSHEET),
    ITI_MARKSHEET("ITI marksheet", Type.MARKSHEET), DIPLOMA_MARKSHEET("Diploma marksheet", Type.MARKSHEET),
    GRADUATE_MARKSHEET("Graduation marksheet", Type.MARKSHEET), POSTGRADUATE_MARKSHEET("Postgraduation marksheet", Type.MARKSHEET),
    DOCTORATE_MARKSHEET("Doctorate result or marksheet", Type.MARKSHEET), OTHER_MARKSHEET("Other qualification marksheet", Type.MARKSHEET);

    private final String label;
    private final List<Type> proofTypes;
    Slot(String label, Type... proofTypes) { this.label = label; this.proofTypes = List.of(proofTypes); }
    public String label() { return label; }
    public List<Type> proofTypes() { return proofTypes; }
  }

  @Schema(name = "TraineeDocumentApplicability")
  public enum Applicability { REQUIRED }
  @Schema(name = "TraineeDocumentStatus")
  public enum Status { PENDING, VERIFIED, REJECTED }
  @Schema(name = "TraineeDocumentTypeOption")
  public record IdentityOption(IdentityProof type, String label) {}
  @Schema(name = "TraineeDocumentProofOption")
  public record ProofOption(Type type, String label) {}
  @Schema(name = "TraineeDocumentUpload")
  public record Upload(@NotNull Slot slot, IdentityProof identityProof, Type proofType, boolean masked,
                       @Pattern(regexp = "profile|[a-f0-9]{64}") String proofContext) {}
  @Schema(name = "TraineeDocumentReplacement")
  public record Replacement(@Positive int version, IdentityProof identityProof, Type proofType, boolean masked) {}
  @Schema(name = "TraineeDocumentVerdict")
  public record Verdict(@Positive int version, @NotNull Status status, @Size(max = 500) String reason, boolean masked) {}
  @Schema(name = "TraineeDocument")
  public record Document(long id, Slot slot, String requirementLabel, Type type, String typeLabel, String mediaType, int version, Status status,
                         LocalDateTime submittedAt, LocalDateTime reviewedAt, String rejectionReason) {}
  @Schema(name = "TraineeDocumentRequirement")
  public record Requirement(Slot slot, String label, boolean education, Applicability applicability,
                            List<ProofOption> proofOptions, Document document, String proofContext) {}
  public record OwnDocuments(List<IdentityOption> identityOptions, List<Requirement> checklist, String educationLevel,
                             String employmentStatusCode, String employmentStatus, boolean documentsVerified,
                             List<Document> previousStatusProofs) {}
  public record ReviewItem(Document document, String candidate, String registrationNumber, String district, String state,
                           boolean documentsVerified) {}
  public record PrivateFile(String mediaType, byte[] content) {}
}
