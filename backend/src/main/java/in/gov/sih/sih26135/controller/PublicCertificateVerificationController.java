package in.gov.sih.sih26135.controller;

import in.gov.sih.sih26135.response.ApiResponse;
import in.gov.sih.sih26135.service.CertificatePublicVerification;
import in.gov.sih.sih26135.service.CertificatePublicVerification.PublicCertificateDetails;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@SecurityRequirements
public class PublicCertificateVerificationController {
  public static final String LOOKUP_PATH = "/api/v1/public/certificates/resolve";
  public static final String PDF_PATH = "/api/v1/public/certificates/pdf";
  private final CertificatePublicVerification verification;

  public PublicCertificateVerificationController(CertificatePublicVerification verification) {
    this.verification = verification;
  }

  @PostMapping(LOOKUP_PATH)
  public ResponseEntity<ApiResponse<PublicCertificateDetails>> resolvePublicCertificate(@RequestBody CertificateToken input) {
    var certificate = verification.find(input.token());
    return certificate.isPresent() ? response(HttpStatus.OK).body(ApiResponse.ok(certificate.get()))
        : response(HttpStatus.NOT_FOUND).build();
  }

  @PostMapping(value = PDF_PATH, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE, produces = MediaType.APPLICATION_PDF_VALUE)
  public ResponseEntity<byte[]> viewPublicCertificatePdf(@RequestParam("token") String token) {
    var pdf = verification.pdf(token);
    if (pdf.isEmpty()) return response(HttpStatus.NOT_FOUND).build();
    return response(HttpStatus.OK).contentType(MediaType.APPLICATION_PDF)
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename("Verified_Certificate.pdf").build().toString())
        .body(pdf.get());
  }

  private static ResponseEntity.BodyBuilder response(HttpStatus status) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).header("X-Robots-Tag", "noindex, nofollow, noarchive")
        .header("Referrer-Policy", "no-referrer");
  }

  public record CertificateToken(String token) {}
}
