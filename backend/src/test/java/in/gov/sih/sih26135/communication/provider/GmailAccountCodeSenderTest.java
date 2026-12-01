package in.gov.sih.sih26135.communication.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GmailAccountCodeSenderTest {
  private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
  private static final String SEND_URL = "https://gmail.googleapis.com/gmail/v1/users/me/messages/send";
  private static final String FROM = "sender@example.test";
  private static final String RECIPIENT = "recipient+code@example.test";
  private static final String CODE = "074612";
  private static final String REFERENCE = "7f8cb24d-f291-4af9-9760-c441acca906a";
  private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-04-01T00:00:00Z"), ZoneOffset.UTC);
  private static final ObjectMapper JSON = new ObjectMapper();

  private MockRestServiceServer google;
  private RestClient client;
  private GmailAccountCodeSender sender;

  @BeforeEach
  void configureClient() {
    var builder = RestClient.builder();
    google = MockRestServiceServer.bindTo(builder).build();
    client = builder.build();
    sender = new GmailAccountCodeSender(client, CLOCK, "client-id", "client&secret", "refresh+token", FROM);
  }

  @AfterEach
  void allExpectedRequestsWereMade() {
    google.verify();
  }

  @Test
  void sendsBothCodeMessagesToTheirRecipientWithTheSameCachedAccessToken() {
    expectToken("first-access");
    expectSend("first-access", "registration", "X-Registration-Challenge");
    expectSend("first-access", "password reset", "X-Password-Reset-Challenge");

    sender.sendRegistrationCode(RECIPIENT, CODE, REFERENCE);
    sender.sendPasswordResetCode(RECIPIENT, CODE, REFERENCE);
  }

  @Test
  void refreshesOnceAfterUnauthorizedSend() {
    expectToken("old-access");
    google.expect(requestTo(SEND_URL)).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer old-access"))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
    expectToken("new-access");
    expectSend("new-access", "password reset", "X-Password-Reset-Challenge");

    sender.sendPasswordResetCode(RECIPIENT, CODE, REFERENCE);
  }

  @Test
  void refreshesBeforeTheCachedTokenExpires() {
    var clock = mock(Clock.class);
    when(clock.instant()).thenReturn(CLOCK.instant(), CLOCK.instant().plusSeconds(3540));
    sender = new GmailAccountCodeSender(client, clock, "client-id", "client&secret", "refresh+token", FROM);
    expectToken("first-access");
    expectSend("first-access", "registration", "X-Registration-Challenge");
    expectToken("new-access");
    expectSend("new-access", "registration", "X-Registration-Challenge");

    sender.sendRegistrationCode(RECIPIENT, CODE, REFERENCE);
    sender.sendRegistrationCode(RECIPIENT, CODE, REFERENCE);
  }

  @Test
  void rejectsGoogleErrorsWithoutRetryingDeliveryOrDisclosingTheResponse() {
    expectToken("first-access");
    google.expect(requestTo(SEND_URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
        .body("upstream detail " + CODE).contentType(MediaType.TEXT_PLAIN));

    assertThatThrownBy(() -> sender.sendRegistrationCode(RECIPIENT, CODE, REFERENCE))
        .isInstanceOf(GmailAccountCodeSender.DeliveryException.class)
        .hasMessage("Gmail API send returned HTTP 429").hasNoCause();
  }

  @Test
  void failsClosedWhenGoogleRejectsTheRefreshGrant() {
    google.expect(requestTo(TOKEN_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
        .body("upstream token detail").contentType(MediaType.TEXT_PLAIN));

    assertThatThrownBy(() -> sender.sendRegistrationCode(RECIPIENT, CODE, REFERENCE))
        .isInstanceOf(GmailAccountCodeSender.DeliveryException.class)
        .hasMessage("Gmail API token exchange returned HTTP 400").hasNoCause();
  }

  @Test
  void failsClosedWhenTheSenderCredentialsAreMissing() {
    var unconfigured = new GmailAccountCodeSender(client, CLOCK, "client-id", "client-secret", "", FROM);
    assertThat(unconfigured.isConfigured()).isFalse();
    assertThatThrownBy(() -> unconfigured.sendPasswordResetCode(RECIPIENT, CODE, REFERENCE))
        .isInstanceOf(GmailAccountCodeSender.DeliveryException.class)
        .hasMessage("Gmail API credentials are missing");
  }

  private void expectToken(String token) {
    google.expect(requestTo(TOKEN_URL)).andExpect(method(HttpMethod.POST))
        .andExpect(content().contentType(MediaType.APPLICATION_FORM_URLENCODED))
        .andExpect(content().string("grant_type=refresh_token&client_id=client-id&client_secret=client%26secret&refresh_token=refresh%2Btoken"))
        .andRespond(withSuccess("{\"access_token\":\"" + token + "\",\"expires_in\":3600,\"token_type\":\"Bearer\"}",
            MediaType.APPLICATION_JSON));
  }

  private void expectSend(String token, String purpose, String referenceHeader) {
    google.expect(requestTo(SEND_URL)).andExpect(method(HttpMethod.POST))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(request -> {
          var sent = (MockClientHttpRequest) request;
          String raw = JSON.readTree(sent.getBodyAsBytes()).get("raw").asText();
          try {
            var message = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(raw)));
            assertThat(message.getRecipients(Message.RecipientType.TO)).extracting(Object::toString).containsExactly(RECIPIENT);
            assertThat(message.getFrom()).extracting(Object::toString).containsExactly("Skill India Platform <" + FROM + ">");
            assertThat(message.getSubject()).isEqualTo("Skill India " + purpose + " code");
            assertThat(message.getHeader(referenceHeader, null)).isEqualTo(REFERENCE);
            assertThat(message.getContent().toString()).contains(CODE, "expires in 5 minutes");
          } catch (MessagingException ex) {
            throw new AssertionError("Expected a valid Gmail MIME message", ex);
          }
        })
        .andRespond(withSuccess("{\"id\":\"message-id\",\"threadId\":\"thread-id\",\"labelIds\":[\"SENT\"]}", MediaType.APPLICATION_JSON));
  }
}
