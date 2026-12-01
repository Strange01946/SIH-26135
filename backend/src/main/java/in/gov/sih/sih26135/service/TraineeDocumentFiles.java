package in.gov.sih.sih26135.service;

import in.gov.sih.sih26135.exception.BadRequestException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class TraineeDocumentFiles {
  private static final int LIMIT = 5 * 1024 * 1024;
  private static final int IV_BYTES = 12;
  private final SecureRandom random = new SecureRandom();
  private final String configuredKey;
  private final Path localKeyFile;
  private final boolean localDemo;
  private SecretKeySpec key;

  public TraineeDocumentFiles(@Value("${SIH_TRAINEE_DOCUMENT_KEY:}") String configuredKey,
      @Value("${SIH_TRAINEE_DOCUMENT_KEY_FILE:${user.home}/.sih26135/trainee-documents.key}") String localKeyFile,
      Environment environment) {
    this.configuredKey = configuredKey;
    this.localKeyFile = Path.of(localKeyFile).toAbsolutePath();
    this.localDemo = environment.acceptsProfiles(Profiles.of("local-demo"));
  }

  public Encrypted encrypt(MultipartFile file, String binding) {
    if (file.isEmpty() || file.getSize() > LIMIT) {
      throw new BadRequestException("Choose a PDF, JPEG or PNG file up to 5 MB.", "INVALID_TRAINEE_DOCUMENT_FILE");
    }
    byte[] bytes;
    try (var input = file.getInputStream()) {
      bytes = input.readNBytes(LIMIT + 1);
    } catch (IOException ex) {
      throw new BadRequestException("The document could not be read.", "INVALID_TRAINEE_DOCUMENT_FILE");
    }
    if (bytes.length > LIMIT) {
      throw new BadRequestException("Choose a PDF, JPEG or PNG file up to 5 MB.", "INVALID_TRAINEE_DOCUMENT_FILE");
    }
    String media = mediaType(bytes);
    try {
      byte[] iv = new byte[IV_BYTES];
      random.nextBytes(iv);
      byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, iv, binding).doFinal(bytes);
      byte[] packaged = Arrays.copyOf(iv, iv.length + encrypted.length);
      System.arraycopy(encrypted, 0, packaged, iv.length, encrypted.length);
      return new Encrypted(media, packaged);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("The document could not be protected", ex);
    }
  }

  public byte[] decrypt(byte[] packaged, String binding) {
    try {
      return cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(packaged, IV_BYTES), binding)
          .doFinal(packaged, IV_BYTES, packaged.length - IV_BYTES);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("The stored document could not be read", ex);
    }
  }

  private Cipher cipher(int mode, byte[] iv, String binding) throws GeneralSecurityException {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, key(), new GCMParameterSpec(128, iv));
    cipher.updateAAD(binding.getBytes(StandardCharsets.UTF_8));
    return cipher;
  }

  private synchronized SecretKeySpec key() {
    if (key != null) return key;
    byte[] bytes;
    try {
      if (!configuredKey.isBlank()) {
        bytes = Base64.getDecoder().decode(configuredKey.strip());
      } else if (localDemo) {
        bytes = localKey();
      } else {
        throw new IllegalStateException("Configure the trainee document encryption key");
      }
    } catch (IOException | IllegalArgumentException ex) {
      throw new IllegalStateException("The trainee document encryption key is unavailable", ex);
    }
    if (bytes.length != 32) throw new IllegalStateException("The trainee document key must contain 32 bytes");
    key = new SecretKeySpec(bytes, "AES");
    return key;
  }

  private byte[] localKey() throws IOException {
    if (!Files.exists(localKeyFile)) {
      Files.createDirectories(localKeyFile.getParent());
      byte[] generated = new byte[32];
      random.nextBytes(generated);
      try {
        Files.write(localKeyFile, generated, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
      } catch (FileAlreadyExistsException ignored) {
        // A second local instance already provisioned the key.
      }
    }
    return Files.readAllBytes(localKeyFile);
  }

  private static String mediaType(byte[] bytes) {
    byte[] png = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
    if (bytes.length > 8 && Arrays.equals(bytes, 0, 8, png, 0, 8)) return "image/png";
    if (bytes.length > 5 && Arrays.equals(bytes, 0, 5, "%PDF-".getBytes(StandardCharsets.US_ASCII), 0, 5)) {
      return "application/pdf";
    }
    if (bytes.length > 4 && (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255
        && (bytes[bytes.length - 2] & 255) == 255 && (bytes[bytes.length - 1] & 255) == 217) return "image/jpeg";
    throw new BadRequestException("Choose a PDF, JPEG or PNG file up to 5 MB.", "INVALID_TRAINEE_DOCUMENT_FILE");
  }

  public record Encrypted(String mediaType, byte[] bytes) {}
}
