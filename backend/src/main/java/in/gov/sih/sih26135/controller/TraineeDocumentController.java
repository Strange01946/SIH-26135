package in.gov.sih.sih26135.controller;

import in.gov.sih.sih26135.dto.trainee.TraineeDocuments;
import in.gov.sih.sih26135.response.ApiResponse;
import in.gov.sih.sih26135.response.PagedResponse;
import in.gov.sih.sih26135.service.TraineeDocumentService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Validated
@RequestMapping("/api/v1")
@SecurityRequirement(name = "bearerAuth")
public class TraineeDocumentController {
  private static final String TRAINEE = "hasAuthority('ROLE_trainee')";
  private static final String REVIEWER = "hasAnyAuthority('ROLE_super_admin','ROLE_state_admin','ROLE_district_officer')";
  private final TraineeDocumentService documents;

  public TraineeDocumentController(TraineeDocumentService documents) { this.documents = documents; }

  @GetMapping("/trainees/me/documents")
  @PreAuthorize(TRAINEE)
  public ApiResponse<TraineeDocuments.OwnDocuments> ownTraineeDocuments() {
    return ApiResponse.ok(documents.own());
  }

  @PostMapping(value = "/trainees/me/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize(TRAINEE)
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<Long> uploadTraineeDocument(@Valid @RequestPart("submission") TraineeDocuments.Upload input,
      @RequestPart("file") MultipartFile file) {
    return ApiResponse.ok(documents.submit(input, file));
  }

  @PostMapping(value = "/trainees/me/documents/{id}/replacement", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize(TRAINEE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void replaceTraineeDocument(@PathVariable @Positive long id,
      @Valid @RequestPart("submission") TraineeDocuments.Replacement input, @RequestPart("file") MultipartFile file) {
    documents.replace(id, input, file);
  }

  @GetMapping("/trainees/me/documents/{id}/file")
  @PreAuthorize(TRAINEE)
  public ResponseEntity<byte[]> downloadOwnTraineeDocument(@PathVariable @Positive long id) {
    return download(id, documents.ownFile(id));
  }

  @GetMapping("/admin/trainee-documents")
  @PreAuthorize(REVIEWER)
  public ApiResponse<PagedResponse<TraineeDocuments.ReviewItem>> traineeDocumentReviewQueue(
      @RequestParam(defaultValue = "PENDING") TraineeDocuments.Status status,
      @RequestParam(defaultValue = "") @Size(max = 100) String search, @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
    return ApiResponse.ok(documents.queue(status, search, page, size));
  }

  @GetMapping("/admin/trainee-documents/{id}/file")
  @PreAuthorize(REVIEWER)
  public ResponseEntity<byte[]> downloadTraineeDocumentForReview(@PathVariable @Positive long id) {
    return download(id, documents.reviewFile(id));
  }

  @PostMapping("/admin/trainee-documents/{id}/verdict")
  @PreAuthorize(REVIEWER)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void reviewTraineeDocument(@PathVariable @Positive long id, @Valid @RequestBody TraineeDocuments.Verdict verdict) {
    documents.review(id, verdict);
  }

  private ResponseEntity<byte[]> download(long id, TraineeDocuments.PrivateFile file) {
    String extension = switch (file.mediaType()) {
      case "image/jpeg" -> "jpg";
      case "image/png" -> "png";
      default -> "pdf";
    };
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.mediaType()))
        .header("X-Content-Type-Options", "nosniff")
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("document-" + id + "." + extension).build().toString())
        .body(file.content());
  }
}
