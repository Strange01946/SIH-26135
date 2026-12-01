package in.gov.sih.sih26135.service;

import java.net.URI;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CertificatePublicVerification {
  private static final String VERIFY_PATH = "/certificates/verify#";
  private static final SecureRandom RANDOM = new SecureRandom();
  private final JdbcTemplate jdbc;
  private final String publicOrigin;

  public CertificatePublicVerification(JdbcTemplate jdbc, @Value("${certificates.public-origin:}") String configuredOrigin) {
    this.jdbc = jdbc;
    this.publicOrigin = validateOrigin(configuredOrigin);
  }

  // Call only after the requester has passed the existing certificate download authorization.
  @Transactional
  public String linkFor(long certificationId) {
    if (publicOrigin == null) return null;
    var existing = jdbc.queryForList("""
        SELECT verification_token FROM certificate_verification_links WHERE certification_id=?
        """, String.class, certificationId);
    if (!existing.isEmpty()) return address(existing.get(0));

    byte[] random = new byte[24];
    RANDOM.nextBytes(random);
    jdbc.update("""
        INSERT INTO certificate_verification_links(certification_id,verification_token) VALUES (?,?)
        ON DUPLICATE KEY UPDATE verification_token=certificate_verification_links.verification_token
        """, certificationId, HexFormat.of().formatHex(random));
    String token = jdbc.queryForObject("""
        SELECT verification_token FROM certificate_verification_links WHERE certification_id=? FOR UPDATE
        """, String.class, certificationId);
    return address(token);
  }

  public Optional<PublicCertificateDetails> find(String token) {
    if (token == null || !token.matches("[0-9a-f]{48}")) return Optional.empty();
    return jdbc.query("""
        SELECT c.certificate_number,CONCAT_WS(' ',t.first_name,NULLIF(t.middle_name,''),NULLIF(t.last_name,'')),
          cr.course_name,NULLIF(TRIM(c.issuing_body),''),c.issue_date,
          CASE WHEN cs.status_code<>'ISSUED' THEN cs.status_code
            WHEN c.expiry_date<CURRENT_DATE THEN 'EXPIRED'
            WHEN vs.status_code='REJECTED' THEN 'REJECTED'
            ELSE 'ISSUED' END,%s
        FROM certificate_verification_links l JOIN certifications c USING (certification_id)
        JOIN trainees t USING (trainee_id) JOIN courses cr USING (course_id)
        JOIN ref_certificate_status cs USING (certificate_status_id)
        JOIN ref_certificate_verification_status vs USING (certificate_verification_status_id)
        WHERE l.verification_token=? AND c.deleted_at IS NULL AND t.deleted_at IS NULL AND c.issue_date<=CURRENT_DATE
        """.formatted(TraineeDocumentService.badgeSql("t.trainee_id")),
        (rs, row) -> new PublicCertificateDetails(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
            rs.getObject(5, LocalDate.class), rs.getString(6), rs.getBoolean(7)), token).stream().findFirst();
  }

  public Optional<byte[]> pdf(String token) {
    return find(token).filter(details -> "ISSUED".equals(details.status())).map(details ->
        LandscapeAssessmentPdf.render("Certificate of Competency", "ISSUED", details.traineeName(), null,
            List.of(new LandscapeAssessmentPdf.Field("TRAINING", details.training()),
                new LandscapeAssessmentPdf.Field("ISSUE DATE", details.issueDate().toString()),
                new LandscapeAssessmentPdf.Field("ISSUING BODY", details.issuer() == null ? "Issuer not recorded" : details.issuer()),
                new LandscapeAssessmentPdf.Field("CERTIFICATE NUMBER", details.certificateNumber())),
            List.of(), "Public certificate copy", "Use the verification link to check the current certificate status.",
            null, publicOrigin == null ? null : address(token)));
  }

  private String address(String token) {
    return publicOrigin + VERIFY_PATH + token;
  }

  private static String validateOrigin(String value) {
    if (value.isBlank()) return null;
    URI origin;
    try {
      origin = URI.create(value.strip());
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException("CERTIFICATE_PUBLIC_ORIGIN must be an HTTPS origin or a loopback HTTP origin.", ex);
    }
    String host = origin.getHost();
    boolean localHttp = host != null && "http".equalsIgnoreCase(origin.getScheme())
        && Set.of("localhost", "127.0.0.1", "[::1]").contains(host.toLowerCase(Locale.ROOT));
    if (host == null || !("https".equalsIgnoreCase(origin.getScheme()) || localHttp) || origin.getPort() > 65535
        || origin.getRawUserInfo() != null || origin.getRawQuery() != null || origin.getRawFragment() != null
        || !Set.of("", "/").contains(origin.getRawPath())) {
      throw new IllegalArgumentException("CERTIFICATE_PUBLIC_ORIGIN must be an HTTPS origin or a loopback HTTP origin.");
    }
    return origin.getScheme() + "://" + origin.getRawAuthority();
  }

  public record PublicCertificateDetails(String certificateNumber, String traineeName, String training, String issuer,
                                         LocalDate issueDate, String status, boolean documentsVerified) {}
}
