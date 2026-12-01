package in.gov.sih.sih26135.communication.provider;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Properties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Sends registration and password recovery messages from the authorized Gmail account. */
@Component
public class GmailAccountCodeSender {
  private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
  private static final String SEND_URL = "https://gmail.googleapis.com/gmail/v1/users/me/messages/send";

  private final RestClient http;
  private final Clock clock;
  private final String clientId;
  private final String clientSecret;
  private final String refreshToken;
  private final String fromEmail;
  private AccessToken cachedToken;

  @Autowired
  public GmailAccountCodeSender(@Value("${registration.email-otp.gmail.client-id:}") String clientId,
      @Value("${registration.email-otp.gmail.client-secret:}") String clientSecret,
      @Value("${registration.email-otp.gmail.refresh-token:}") String refreshToken,
      @Value("${registration.email-otp.gmail.from-email:}") String fromEmail) {
    this(googleClient(), Clock.systemUTC(), clientId, clientSecret, refreshToken, fromEmail);
  }

  GmailAccountCodeSender(RestClient http, Clock clock, String clientId, String clientSecret,
      String refreshToken, String fromEmail) {
    this.http = http;
    this.clock = clock;
    this.clientId = clientId.strip();
    this.clientSecret = clientSecret.strip();
    this.refreshToken = refreshToken.strip();
    this.fromEmail = fromEmail.strip();
  }

  private static RestClient googleClient() {
    var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    var requests = new JdkClientHttpRequestFactory(client);
    requests.setReadTimeout(Duration.ofSeconds(6));
    return RestClient.builder().requestFactory(requests).build();
  }

  public boolean isConfigured() {
    return !clientId.isEmpty() && !clientSecret.isEmpty() && !refreshToken.isEmpty() && !fromEmail.isEmpty();
  }

  public void sendRegistrationCode(String email, String code, String reference) {
    send(email, code, reference, "registration", "X-Registration-Challenge");
  }

  public void sendPasswordResetCode(String email, String code, String reference) {
    send(email, code, reference, "password reset", "X-Password-Reset-Challenge");
  }

  private void send(String email, String code, String reference, String purpose, String referenceHeader) {
    if (!isConfigured()) throw new DeliveryException("Gmail API credentials are missing");
    try {
      String raw = encode(email, code, reference, purpose, referenceHeader);
      AccessToken token = token(null);
      if (!submit(raw, token.value()) && !submit(raw, token(token).value())) {
        throw rejected("send", HttpStatus.UNAUTHORIZED.value());
      }
    } catch (MessagingException | IOException ex) {
      throw new DeliveryException("Gmail API message could not be prepared");
    } catch (RestClientException ex) {
      throw new DeliveryException("Gmail API HTTPS request failed");
    }
  }

  private String encode(String email, String code, String reference, String purpose, String referenceHeader)
      throws MessagingException, IOException {
    var message = new MimeMessage(Session.getInstance(new Properties()));
    var helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
    helper.setValidateAddresses(true);
    helper.setFrom(fromEmail, "Skill India Platform");
    helper.setTo(email);
    helper.setSubject("Skill India " + purpose + " code");
    helper.setText("Your Skill India " + purpose + " code is " + code + ". It expires in 5 minutes.\n"
        + "Enter it only on the platform. If you did not request a code, you can ignore this message.");
    message.setHeader(referenceHeader, reference);
    message.saveChanges();
    var bytes = new ByteArrayOutputStream();
    message.writeTo(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
  }

  private synchronized AccessToken token(AccessToken rejectedToken) {
    Instant now = clock.instant();
    if (cachedToken != null && cachedToken != rejectedToken && cachedToken.refreshAfter().isAfter(now)) return cachedToken;
    cachedToken = null;
    String form = "grant_type=refresh_token&client_id=" + formValue(clientId)
        + "&client_secret=" + formValue(clientSecret) + "&refresh_token=" + formValue(refreshToken);
    var issued = http.post().uri(TOKEN_URL).contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .contentLength(form.length())
        .body(output -> output.write(form.getBytes(StandardCharsets.UTF_8)))
        .exchange((request, response) -> {
          if (!response.getStatusCode().is2xxSuccessful()) throw rejected("token exchange", response.getStatusCode().value());
          return response.bodyTo(TokenResponse.class);
        });
    if (issued == null || issued.accessToken() == null || issued.accessToken().isBlank() || issued.expiresIn() <= 0) {
      throw new DeliveryException("Gmail API token response was incomplete");
    }
    long refreshIn = issued.expiresIn() - Math.min(60, issued.expiresIn() / 2);
    cachedToken = new AccessToken(issued.accessToken(), now.plusSeconds(refreshIn));
    return cachedToken;
  }

  /** Only a rejected bearer token is retried. An ambiguous delivery may already have been accepted. */
  private boolean submit(String raw, String token) {
    String json = "{\"raw\":\"" + raw + "\"}";
    return Boolean.TRUE.equals(http.post().uri(SEND_URL).contentType(MediaType.APPLICATION_JSON)
        .headers(headers -> headers.setBearerAuth(token))
        .contentLength(json.length())
        .body(output -> output.write(json.getBytes(StandardCharsets.UTF_8)))
        .exchange((request, response) -> {
          var status = response.getStatusCode();
          if (status.value() == HttpStatus.UNAUTHORIZED.value()) return false;
          if (!status.is2xxSuccessful()) throw rejected("send", status.value());
          var sent = response.bodyTo(SentMessage.class);
          if (sent == null || sent.id() == null || sent.id().isBlank()) {
            throw new DeliveryException("Gmail API send response was incomplete");
          }
          return true;
        }));
  }

  private static String formValue(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  private static DeliveryException rejected(String operation, int status) {
    return new DeliveryException("Gmail API " + operation + " returned HTTP " + status);
  }

  private record AccessToken(String value, Instant refreshAfter) {}
  private record TokenResponse(@JsonProperty("access_token") String accessToken, @JsonProperty("expires_in") long expiresIn) {}
  private record SentMessage(String id) {}

  public static final class DeliveryException extends RuntimeException {
    private DeliveryException(String message) {
      super(message);
    }
  }
}
