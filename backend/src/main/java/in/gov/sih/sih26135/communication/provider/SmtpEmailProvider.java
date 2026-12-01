package in.gov.sih.sih26135.communication.provider;

import in.gov.sih.sih26135.communication.config.CommunicationProperties;
import in.gov.sih.sih26135.communication.dto.ProviderDeliveryResult;
import in.gov.sih.sih26135.communication.model.CommunicationChannel;
import in.gov.sih.sih26135.event.CommunicationTriggerEvent;
import in.gov.sih.sih26135.exception.BadRequestException;
import jakarta.mail.MessagingException;
import jakarta.mail.Transport;
import jakarta.mail.internet.MimeMessage;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * Concrete SMTP Email provider implementing real outbound email delivery
 * via authenticated Gmail SMTP (or configured custom SMTP host).
 *
 * <p>Standard Port: 587 with STARTTLS enabled.
 * <p>Authentication: Gmail Username and App Password.
 */
@Component
public class SmtpEmailProvider implements EmailCommunicationProvider {

  private static final Logger log = LoggerFactory.getLogger(SmtpEmailProvider.class);

  private final CommunicationProperties properties;
  private JavaMailSender customMailSender;

  @Autowired
  public SmtpEmailProvider(CommunicationProperties properties) {
    this.properties = Objects.requireNonNull(properties, "CommunicationProperties is required");
  }

  /**
   * Package-private or test setter to inject a mocked/configured JavaMailSender.
   */
  void setMailSender(JavaMailSender mailSender) {
    this.customMailSender = mailSender;
  }

  private JavaMailSender getMailSender() {
    if (customMailSender != null) {
      return customMailSender;
    }
    return configuredMailSender();
  }

  private JavaMailSenderImpl configuredMailSender() {
    CommunicationProperties.SmtpConfig config = properties.getSmtp();
    JavaMailSenderImpl sender = new JavaMailSenderImpl();
    sender.setHost(config.getHost());
    sender.setPort(config.getPort());
    sender.setUsername(config.getUsername());
    sender.setPassword(config.getPassword());
    sender.setDefaultEncoding(StandardCharsets.UTF_8.name());

    Properties props = sender.getJavaMailProperties();
    props.put("mail.transport.protocol", "smtp");
    props.put("mail.smtp.auth", String.valueOf(config.isAuth()));
    props.put("mail.smtp.starttls.enable", String.valueOf(config.isStarttls()));
    props.put("mail.smtp.starttls.required", String.valueOf(config.isStarttls()));
    props.put("mail.smtp.ssl.checkserveridentity", "true");
    props.put("mail.debug", "false");
    props.put("mail.smtp.connectiontimeout", config.getConnectionTimeoutMs());
    props.put("mail.smtp.timeout", config.getTimeoutMs());
    props.put("mail.smtp.writetimeout", config.getWriteTimeoutMs());

    return sender;
  }

  public boolean registrationDeliveryConfigured() {
    var config = properties.getSmtp();
    return config.isConfigured() && config.isAuth() && config.isStarttls();
  }

  public void sendRegistrationCode(String email, String code, String requestReference) throws MessagingException, java.io.UnsupportedEncodingException {
    sendAccountCode(email, code, requestReference, "registration", "X-Registration-Challenge");
  }

  public void sendPasswordResetCode(String email, String code, String requestReference) throws MessagingException, java.io.UnsupportedEncodingException {
    sendAccountCode(email, code, requestReference, "password reset", "X-Password-Reset-Challenge");
  }

  private void sendAccountCode(String email, String code, String requestReference, String purpose, String referenceHeader)
      throws MessagingException, java.io.UnsupportedEncodingException {
    if (!registrationDeliveryConfigured()) throw new IllegalStateException("Account email SMTP is unavailable");
    var sender = configuredMailSender();
    var message = sender.createMimeMessage();
    var helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
    helper.setFrom(properties.getSmtp().getFromEmail(), "Skill India Platform");
    helper.setTo(email);
    helper.setSubject("Skill India " + purpose + " code");
    helper.setText("Your Skill India " + purpose + " code is " + code + ". It expires in 5 minutes.\n"
        + "Enter it only on the platform. If you did not request a code, you can ignore this message.");
    message.setHeader(referenceHeader, requestReference);
    message.saveChanges();

    var transport = connectRegistrationMail(sender);
    try {
      transport.sendMessage(message, message.getAllRecipients());
    } finally {
      closeTransport(transport);
    }
  }

  private static Transport connectRegistrationMail(JavaMailSenderImpl sender) throws MessagingException {
    for (int attempt = 0; ; attempt++) {
      Transport transport = sender.getSession().getTransport("smtp");
      try {
        transport.connect(sender.getHost(), sender.getPort(), sender.getUsername(), sender.getPassword());
        return transport;
      } catch (MessagingException error) {
        closeTransport(transport);
        if (attempt != 0 || !transientConnectionFailure(error)) throw error;
      }
    }
  }

  private static boolean transientConnectionFailure(MessagingException error) {
    for (Throwable cause = error.getCause(); cause != null; cause = cause.getCause()) {
      if (cause instanceof InterruptedIOException || cause instanceof ConnectException || cause instanceof NoRouteToHostException) return true;
    }
    return false;
  }

  private static void closeTransport(Transport transport) {
    try { transport.close(); } catch (MessagingException ignored) { /* A failed QUIT does not undo an accepted message. */ }
  }

  @Override
  public ProviderDeliveryResult sendEmail(String recipientEmail, String subject, String bodyText, String bodyHtml) {
    CommunicationProperties.SmtpConfig config = properties.getSmtp();

    if (!config.isConfigured() && customMailSender == null) {
      String msg = "SMTP credentials (SMTP_USERNAME, SMTP_APP_PASSWORD, SMTP_FROM_EMAIL) are not configured";
      log.error("[SmtpEmailProvider] Live delivery failed: {}", msg);
      throw new IllegalStateException(msg);
    }

    if (recipientEmail == null || recipientEmail.isBlank()) {
      throw new BadRequestException("Recipient email address is required for Email delivery", "RECIPIENT_EMAIL_REQUIRED");
    }

    String targetEmail = recipientEmail.trim();
    if (properties.isLiveRecipientOverrideEnabled()) {
      String overrideEmail = config.getLiveTestEmail();
      if (overrideEmail == null || overrideEmail.isBlank()) {
        log.error("[SmtpEmailProvider] FATAL: Live recipient override is enabled, but required test email is missing (SIH_LIVE_TEST_EMAIL)");
        throw new IllegalStateException("Live recipient override is enabled, but required override test email is missing or blank. Refusing to dispatch to real candidate contact.");
      }
      targetEmail = overrideEmail.trim();
      log.info("[SmtpEmailProvider] Safe trial override: routing dispatch from {} to authorized test email {}",
          CommunicationTriggerEvent.maskRecipient(recipientEmail),
          CommunicationTriggerEvent.maskRecipient(targetEmail));
    }

    log.info("[SmtpEmailProvider] Initiating outbound SMTP email to {} with subject '{}'",
        CommunicationTriggerEvent.maskRecipient(targetEmail), subject);

    String fromAddress = (config.getFromEmail() != null && !config.getFromEmail().isBlank())
        ? config.getFromEmail().trim()
        : config.getUsername();

    String messageId = "SMTP_" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);

    try {
      JavaMailSender mailSender = getMailSender();
      MimeMessage mimeMessage = mailSender.createMimeMessage();
      MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, StandardCharsets.UTF_8.name());

      helper.setFrom(fromAddress, "Skill India Platform");
      helper.setTo(targetEmail);
      helper.setSubject(subject);

      if (bodyHtml != null && !bodyHtml.isBlank()) {
        helper.setText(bodyText != null ? bodyText : "", bodyHtml);
      } else {
        helper.setText(bodyText != null ? bodyText : "", false);
      }

      mimeMessage.setHeader("X-Message-ID", messageId);
      mailSender.send(mimeMessage);

      log.info("[SmtpEmailProvider] Outbound email accepted by SMTP server: messageId={}", messageId);
      return ProviderDeliveryResult.success(
          CommunicationChannel.EMAIL,
          getProviderName(),
          messageId,
          "SENT",
          "{\"status\":250,\"messageId\":\"" + messageId + "\",\"protocol\":\"SMTP\"}"
      );

    } catch (Exception ex) {
      String sanitizedMsg = CommunicationTriggerEvent.maskRecipient(ex.getMessage());
      log.error("[SmtpEmailProvider] SMTP delivery error: {}", sanitizedMsg, ex);
      return ProviderDeliveryResult.failure(
          CommunicationChannel.EMAIL,
          getProviderName(),
          null,
          "SMTP_DELIVERY_FAILURE",
          sanitizedMsg,
          null
      );
    }
  }

  @Override
  public String getProviderName() {
    return "SmtpEmailProvider";
  }
}
