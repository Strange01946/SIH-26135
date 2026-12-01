package in.gov.sih.sih26135.service.auth;

import in.gov.sih.sih26135.dto.auth.PasswordReset;
import in.gov.sih.sih26135.entity.RefUserStatus;
import in.gov.sih.sih26135.entity.User;
import in.gov.sih.sih26135.exception.BadRequestException;
import in.gov.sih.sih26135.exception.BaseException;
import in.gov.sih.sih26135.repository.RefUserStatusRepository;
import in.gov.sih.sih26135.repository.UserRepository;
import in.gov.sih.sih26135.service.AuditLogService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasswordResetService {
  private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
  private final RegistrationEmailVerification otp;
  private final UserRepository users;
  private final RefUserStatusRepository statuses;
  private final PasswordEncoder passwords;
  private final TaskExecutor delivery;
  private final AuditLogService audit;

  public PasswordResetService(RegistrationEmailVerification otp, UserRepository users, RefUserStatusRepository statuses,
      PasswordEncoder passwords, @Qualifier("passwordResetDelivery") TaskExecutor delivery, AuditLogService audit) {
    this.otp = otp;
    this.users = users;
    this.statuses = statuses;
    this.passwords = passwords;
    this.delivery = delivery;
    this.audit = audit;
  }

  @Bean(defaultCandidate = false)
  static ThreadPoolTaskExecutor passwordResetDelivery() {
    var executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(2);
    executor.setMaxPoolSize(2);
    executor.setQueueCapacity(8);
    executor.setThreadNamePrefix("password-reset-");
    return executor;
  }

  public PasswordReset.Challenge request(PasswordReset.Request input, String remoteAddress) {
    otp.limitResetRequests(remoteAddress);
    UUID id = UUID.randomUUID();
    try {
      delivery.execute(() -> deliver(RegistrationEmailVerification.normalize(input.usernameOrEmail()), remoteAddress, id));
    } catch (RejectedExecutionException ex) {
      log.warn("Password reset delivery queue is full");
    }
    // Every identifier gets the same response before account lookup or email delivery.
    return new PasswordReset.Challenge(id, RegistrationEmailVerification.CODE_TTL, RegistrationEmailVerification.RESEND_DELAY);
  }

  private void deliver(String identifier, String address, UUID id) {
    try {
      var account = users.findByEmail(identifier).or(() -> users.findByUsername(identifier)).orElse(null);
      if (account == null || !eligible(account, statusCode(account))) return;
      otp.requestResetDelivery(account, address, id);
    } catch (BaseException ex) {
      if (ex.getStatus().is5xxServerError()) log.warn("Password reset email delivery unavailable ({})", ex.getErrorCode());
    } catch (RuntimeException ex) {
      log.warn("Password reset email request failed ({})", ex.getClass().getSimpleName());
    }
  }

  @Transactional
  public void reset(PasswordReset.Complete input) {
    if (!input.newPassword().equals(input.confirmPassword())) {
      throw new BadRequestException("New passwords must match.", "PASSWORD_RESET_PASSWORD_MISMATCH");
    }
    var grant = otp.lockResetGrant(input.verificationToken());
    var account = users.findByIdForUpdate(grant.accountId()).orElseThrow(RegistrationEmailVerification::invalidResetGrant);
    String status = statusCode(account);
    if (!eligible(account, status)) throw RegistrationEmailVerification.invalidResetGrant();
    otp.consumeResetGrant(grant, account);
    account.setPasswordHash(passwords.encode(input.newPassword()));
    account.setPasswordAlgo("argon2id");
    account.setMustChangePassword(false);
    account.setFailedLoginCount(0);
    account.setLockedUntil(null);
    if (status.equals("LOCKED")) {
      account.setUserStatusId(statuses.findByStatusCode("ACTIVE").orElseThrow().getId());
    }
    account.setSessionVersion(account.getSessionVersion() + 1);
    users.save(account);
    audit.recordStateChange("UPDATE", "User", account.getId(), "Password changed through email recovery", null,
        Map.of("passwordReset", true), List.of());
  }

  private String statusCode(User account) {
    return statuses.findById(account.getUserStatusId()).map(RefUserStatus::getStatusCode).orElse("");
  }

  private static boolean eligible(User account, String status) {
    return account.getDeletedAt() == null && account.getEmail() != null && !account.getEmail().isBlank()
        && (status.equals("ACTIVE") || status.equals("PENDING") || (status.equals("LOCKED") && account.getLockedUntil() != null));
  }
}
