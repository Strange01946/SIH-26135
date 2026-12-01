package in.gov.sih.sih26135.service.auth;

import in.gov.sih.sih26135.communication.provider.GmailAccountCodeSender;
import in.gov.sih.sih26135.dto.auth.PasswordReset;
import in.gov.sih.sih26135.dto.registration.RegistrationEmailOtp;
import in.gov.sih.sih26135.dto.registration.RegistrationEmailOtp.Kind;
import in.gov.sih.sih26135.entity.User;
import in.gov.sih.sih26135.exception.BaseException;
import in.gov.sih.sih26135.exception.ConflictException;
import in.gov.sih.sih26135.exception.RateLimitExceededException;
import in.gov.sih.sih26135.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RegistrationEmailVerification {
  private static final Logger log = LoggerFactory.getLogger(RegistrationEmailVerification.class);
  static final int CODE_TTL = 300;
  static final int RESEND_DELAY = 60;
  private static final int MAX_ATTEMPTS = 5;
  private static final Pattern TOKEN = Pattern.compile("[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}");
  private static final String READ_CHALLENGE = """
      SELECT challenge_id,request_key,code_hash,verification_hash,state,failed_attempts,expires_at,resend_at,account_id
      FROM registration_otp_challenges WHERE
      """;
  private static final RowMapper<Stored> MAP = (rs, row) -> new Stored(rs.getString(1), rs.getBytes(2), rs.getBytes(3),
      rs.getBytes(4), rs.getString(5), rs.getInt(6), rs.getObject(7, LocalDateTime.class), rs.getObject(8, LocalDateTime.class),
      rs.getObject(9, Long.class));

  private final SecureRandom random = new SecureRandom();
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transactions;
  private final UserRepository users;
  private final GmailAccountCodeSender mail;
  private final SecretKeySpec key;

  public RegistrationEmailVerification(JdbcTemplate jdbc, PlatformTransactionManager manager, UserRepository users,
      GmailAccountCodeSender mail, @Value("${registration.email-otp.hmac-key:}") String configuredKey) {
    this.jdbc = jdbc;
    this.users = users;
    this.mail = mail;
    this.transactions = new TransactionTemplate(manager);
    transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    byte[] bytes = configuredKey.isBlank() ? new byte[0] : Base64.getDecoder().decode(configuredKey);
    if (bytes.length != 0 && bytes.length < 32) throw new IllegalArgumentException("Registration OTP HMAC key requires at least 32 bytes");
    key = bytes.length == 0 ? null : new SecretKeySpec(bytes, "HmacSHA256");
  }

  public RegistrationEmailOtp.Challenge send(RegistrationEmailOtp.Request request, String remoteAddress) {
    requireKey();
    if (!mail.isConfigured()) throw unavailable();
    String email = normalize(request.email());
    if (request.username().strip().length() < 3) throw new OtpError(HttpStatus.BAD_REQUEST, "REGISTRATION_OTP_USERNAME");
    byte[] emailKey = digest("email", email);
    byte[] requestKey = requestKey(email, request.username(), request.kind());
    String id = UUID.randomUUID().toString();
    String code = transactions.execute(status -> reserve(email, remoteAddress, emailKey, requestKey, id, Purpose.REGISTRATION, null));
    deliver(email, code, id, Purpose.REGISTRATION);
    return new RegistrationEmailOtp.Challenge(UUID.fromString(id), CODE_TTL, RESEND_DELAY);
  }

  void requestResetDelivery(User account, String address, UUID challenge) {
    requireKey();
    if (!mail.isConfigured()) throw unavailable();
    String email = normalize(account.getEmail());
    byte[] emailKey = digest("password-reset-account", account.getId().toString());
    byte[] binding = resetBinding(account);
    String id = challenge.toString();
    String code = transactions.execute(status -> reserve(email, address, emailKey, binding, id, Purpose.PASSWORD_RESET, account.getId()));
    deliver(email, code, id, Purpose.PASSWORD_RESET);
  }

  void limitResetRequests(String remoteAddress) {
    requireKey();
    transactions.executeWithoutResult(status -> {
      LocalDateTime now = now();
      reserveRate(digest("quota-reset-requests"), now, 300);
      reserveRate(digest("quota-reset-request-source", remoteAddress), now, 30);
    });
  }

  private void deliver(String email, String code, String id, Purpose purpose) {
    try {
      if (purpose == Purpose.REGISTRATION) mail.sendRegistrationCode(email, code, id);
      else mail.sendPasswordResetCode(email, code, id);
    } catch (RuntimeException deliveryError) {
      jdbc.update("UPDATE registration_otp_challenges SET state='FAILED' WHERE challenge_id=? AND state='PENDING'", id);
      String summary = deliveryError instanceof GmailAccountCodeSender.DeliveryException
          ? deliveryError.getMessage() : deliveryError.getClass().getSimpleName();
      log.warn("Account email delivery failed for {} ({})", purpose, summary);
      throw unavailable();
    }
    int updated = jdbc.update("""
        UPDATE registration_otp_challenges SET state='SENT',expires_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6))
        WHERE challenge_id=? AND state='PENDING'
        """, CODE_TTL, id);
    if (updated != 1) throw invalid(purpose);
  }

  private String reserve(String email, String remoteAddress, byte[] emailKey, byte[] requestKey, String id, Purpose purpose, Long accountId) {
    LocalDateTime now = now();
    String code = nextCode();
    jdbc.update("""
        INSERT INTO registration_otp_challenges(email_key,challenge_id,request_key,code_hash,state,expires_at,resend_at,purpose,account_id)
        VALUES (?,?,?,?,'PENDING',?,?,?,?) ON DUPLICATE KEY UPDATE email_key=registration_otp_challenges.email_key
        """, emailKey, id, requestKey, digest("code", id, code), now.plusSeconds(CODE_TTL), now.plusSeconds(RESEND_DELAY),
        purpose.name(), accountId);
    var previous = stored("email_key=? AND purpose=? FOR UPDATE", emailKey, purpose.name());
    if (purpose == Purpose.REGISTRATION && users.existsByEmail(email)) throw new ConflictException("Email is already registered", "EMAIL_ALREADY_EXISTS");
    if (!id.equals(previous.id()) && previous.resendAt().isAfter(now)) throw throttled(now, previous.resendAt());
    reserveRate(digest("quota-service"), now, 100);
    reserveRate(digest("quota-source", remoteAddress), now, 20);
    reserveRate(digest("quota-recipient", deliveryAddress(email)), now, 5);
    if (id.equals(previous.id())) return code;
    while (MessageDigest.isEqual(digest("code", previous.id(), code), previous.codeHash())) code = nextCode();
    jdbc.update("""
        UPDATE registration_otp_challenges SET challenge_id=?,request_key=?,code_hash=?,verification_hash=NULL,
          state='PENDING',failed_attempts=0,expires_at=?,resend_at=? WHERE email_key=?
        """, id, requestKey, digest("code", id, code), now.plusSeconds(CODE_TTL), now.plusSeconds(RESEND_DELAY), emailKey);
    return code;
  }

  @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED, noRollbackFor = OtpError.class)
  public RegistrationEmailOtp.Verification verify(RegistrationEmailOtp.Verify input) {
    return new RegistrationEmailOtp.Verification(verifyCode(input.challengeId(), input.code(), Purpose.REGISTRATION), CODE_TTL);
  }

  @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED, noRollbackFor = OtpError.class)
  public PasswordReset.Verification verifyReset(PasswordReset.Verify input) {
    return new PasswordReset.Verification(verifyCode(input.challengeId(), input.code(), Purpose.PASSWORD_RESET), CODE_TTL);
  }

  private String verifyCode(UUID challengeId, String code, Purpose purpose) {
    requireKey();
    String id = challengeId.toString();
    var current = stored("challenge_id=? AND purpose=? FOR UPDATE", id, purpose.name());
    if (current == null || !current.state().equals("SENT") || !current.expiresAt().isAfter(now())) throw invalid(purpose);
    if (current.failedAttempts() >= MAX_ATTEMPTS) throw attempts(purpose);
    if (!MessageDigest.isEqual(digest("code", id, code), current.codeHash())) {
      jdbc.update("UPDATE registration_otp_challenges SET failed_attempts=failed_attempts+1 WHERE challenge_id=?", id);
      if (current.failedAttempts() + 1 >= MAX_ATTEMPTS) throw attempts(purpose);
      throw invalid(purpose);
    }
    byte[] secret = new byte[32];
    random.nextBytes(secret);
    String token = id + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
    jdbc.update("""
        UPDATE registration_otp_challenges SET state='VERIFIED',verification_hash=?,expires_at=TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(6))
        WHERE challenge_id=?
        """, digest("grant", token), CODE_TTL, id);
    return token;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void consume(String email, String username, Kind kind, String token) {
    if (token == null || !TOKEN.matcher(token).matches()) throw required();
    requireKey();
    String id = token.substring(0, 36);
    email = normalize(email);
    var current = stored("email_key=? AND challenge_id=? AND purpose='REGISTRATION' FOR UPDATE", digest("email", email), id);
    if (current == null || !current.state().equals("VERIFIED") || !current.expiresAt().isAfter(now())
        || !MessageDigest.isEqual(current.requestKey(), requestKey(email, username, kind))
        || !MessageDigest.isEqual(current.verificationHash(), digest("grant", token))) throw required();
    consumeGrant(id);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public ResetGrant lockResetGrant(String token) {
    if (token == null || !TOKEN.matcher(token).matches()) throw invalidResetGrant();
    requireKey();
    String id = token.substring(0, 36);
    var current = stored("challenge_id=? AND purpose='PASSWORD_RESET' FOR UPDATE", id);
    if (current == null || current.accountId() == null || !current.state().equals("VERIFIED") || !current.expiresAt().isAfter(now())
        || !MessageDigest.isEqual(current.verificationHash(), digest("grant", token))) throw invalidResetGrant();
    return new ResetGrant(id, current.accountId(), current.requestKey());
  }

  void consumeResetGrant(ResetGrant grant, User account) {
    if (!MessageDigest.isEqual(grant.binding(), resetBinding(account))) throw invalidResetGrant();
    consumeGrant(grant.id());
  }

  private void consumeGrant(String id) {
    jdbc.update("UPDATE registration_otp_challenges SET state='CONSUMED',verification_hash=NULL WHERE challenge_id=?", id);
  }

  private byte[] resetBinding(User account) {
    return digest("password-reset-request", account.getId().toString(), normalize(account.getEmail()), account.getPasswordHash());
  }

  private void reserveRate(byte[] scope, LocalDateTime now, int limit) {
    jdbc.update("""
        INSERT INTO registration_otp_rate_limits(limiter_key,window_started_at,send_count) VALUES (?,?,0)
        ON DUPLICATE KEY UPDATE limiter_key=registration_otp_rate_limits.limiter_key
        """, scope, now);
    var bucket = jdbc.queryForObject("SELECT window_started_at,send_count FROM registration_otp_rate_limits WHERE limiter_key=? FOR UPDATE",
        (rs, row) -> new Bucket(rs.getObject(1, LocalDateTime.class), rs.getInt(2)), scope);
    if (!bucket.started().plusHours(1).isAfter(now)) {
      jdbc.update("UPDATE registration_otp_rate_limits SET window_started_at=?,send_count=1 WHERE limiter_key=?", now, scope);
    } else {
      if (bucket.count() >= limit) throw throttled(now, bucket.started().plusHours(1));
      jdbc.update("UPDATE registration_otp_rate_limits SET send_count=send_count+1 WHERE limiter_key=?", scope);
    }
  }

  @Scheduled(cron = "0 17 * * * *")
  public void cleanExpired() {
    if (key == null) return;
    jdbc.update("DELETE FROM registration_otp_challenges WHERE expires_at < UTC_TIMESTAMP() - INTERVAL 1 DAY LIMIT 5000");
    jdbc.update("DELETE FROM registration_otp_rate_limits WHERE window_started_at < UTC_TIMESTAMP() - INTERVAL 1 DAY LIMIT 5000");
  }

  private Stored stored(String condition, Object... arguments) {
    return jdbc.query(READ_CHALLENGE + " " + condition, MAP, arguments).stream().findFirst().orElse(null);
  }

  private LocalDateTime now() {
    return jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
  }

  private String nextCode() {
    return String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
  }

  private byte[] requestKey(String email, String username, Kind kind) {
    return digest("request", email, normalize(username), kind.name());
  }

  private byte[] digest(String... parts) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(key);
      for (String part : parts) {
        byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
        mac.update(java.nio.ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        mac.update(bytes);
      }
      return mac.doFinal();
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("Registration email verification is unavailable");
    }
  }

  public static String normalize(String value) {
    return value.strip().toLowerCase(Locale.ROOT);
  }

  private static String deliveryAddress(String email) {
    int at = email.lastIndexOf('@');
    String domain = email.substring(at + 1);
    if (!domain.equals("gmail.com") && !domain.equals("googlemail.com")) return email;
    return email.substring(0, at).split("\\+", 2)[0].replace(".", "") + "@gmail.com";
  }

  private void requireKey() { if (key == null) throw unavailable(); }
  private static OtpError invalid(Purpose purpose) { return new OtpError(HttpStatus.BAD_REQUEST, purpose == Purpose.REGISTRATION
      ? "REGISTRATION_OTP_INVALID" : "PASSWORD_RESET_INVALID_CODE"); }
  private static OtpError attempts(Purpose purpose) { return purpose == Purpose.REGISTRATION
      ? new OtpError(HttpStatus.BAD_REQUEST, "REGISTRATION_OTP_ATTEMPTS") : invalid(purpose); }
  static OtpError invalidResetGrant() { return new OtpError(HttpStatus.BAD_REQUEST, "PASSWORD_RESET_INVALID_GRANT"); }
  private static OtpError required() { return new OtpError(HttpStatus.BAD_REQUEST, "REGISTRATION_EMAIL_VERIFICATION_REQUIRED"); }
  private static OtpError unavailable() { return new OtpError(HttpStatus.SERVICE_UNAVAILABLE, "REGISTRATION_OTP_UNAVAILABLE"); }
  private static RateLimitExceededException throttled(LocalDateTime now, LocalDateTime until) {
    return new RateLimitExceededException("Wait before requesting a new code.", "REGISTRATION_OTP_RATE_LIMIT",
        Math.max(1, Duration.between(now, until).toSeconds() + 1));
  }

  public static final class OtpError extends BaseException {
    private OtpError(HttpStatus status, String code) { super("Registration email verification failed", status, code); }
  }

  private record Stored(String id, byte[] requestKey, byte[] codeHash, byte[] verificationHash, String state,
                        int failedAttempts, LocalDateTime expiresAt, LocalDateTime resendAt, Long accountId) {}
  record ResetGrant(String id, Long accountId, byte[] binding) {}
  private enum Purpose { REGISTRATION, PASSWORD_RESET }
  private record Bucket(LocalDateTime started, int count) {}
}
