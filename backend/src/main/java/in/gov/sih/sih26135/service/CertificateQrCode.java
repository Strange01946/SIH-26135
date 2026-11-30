package in.gov.sih.sih26135.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.awt.Color;
import java.awt.Graphics2D;
import java.util.Map;

public final class CertificateQrCode {
  private CertificateQrCode() {}

  private static BitMatrix encode(String url) {
    try {
      return new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 0, 0,
          Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
    } catch (WriterException ex) {
      throw new IllegalStateException("Could not encode certificate verification link", ex);
    }
  }

  static void paint(Graphics2D graphics, String url, int left, int top, int size) {
    BitMatrix code = encode(url);
    // The PDF page is drawn at twice its point dimensions.
    int modulePixels = size * 2 / code.getWidth();
    int offset = (size * 2 - modulePixels * code.getWidth()) / 2;
    Graphics2D pixels = (Graphics2D) graphics.create();
    try {
      pixels.translate(left, top);
      pixels.scale(0.5, 0.5);
      pixels.setColor(Color.WHITE);
      pixels.fillRect(0, 0, size * 2, size * 2);
      pixels.setColor(Color.BLACK);
      for (int row = 0; row < code.getHeight(); row++) {
        for (int column = 0; column < code.getWidth(); column++) {
          if (code.get(column, row)) {
            pixels.fillRect(offset + column * modulePixels, offset + row * modulePixels, modulePixels, modulePixels);
          }
        }
      }
    } finally {
      pixels.dispose();
    }
  }

  public static String pdfCommands(String url, int left, int bottom, int size) {
    if (url == null) return "";
    BitMatrix code = encode(url);
    int width = code.getWidth();
    StringBuilder commands = new StringBuilder("q\n");
    commands.append(size).append(" 0 0 ").append(size).append(' ').append(left).append(' ').append(bottom).append(" cm\n");
    // Integer module coordinates keep the QR sharp in older, vector certificates.
    commands.append("1 1 1 rg 0 0 1 1 re f\n0 0 0 rg\n");
    String factor = String.format(java.util.Locale.ROOT, "%.8f", 1.0 / width);
    commands.append(factor).append(" 0 0 ").append(factor).append(" 0 0 cm\n");
    for (int row = 0; row < width; row++) {
      for (int column = 0; column < width; column++) {
        if (code.get(column, row)) {
          commands.append(column).append(' ').append(width - 1 - row).append(" 1 1 re\n");
        }
      }
    }
    return commands.append("f\nQ\nBT /F2 9 Tf ").append(left + 12).append(' ').append(bottom - 11)
        .append(" Td (Scan to verify) Tj ET\n").toString();
  }
}
