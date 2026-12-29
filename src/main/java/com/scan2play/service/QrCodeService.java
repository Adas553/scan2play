package com.scan2play.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;

@Service
@Slf4j
public class QrCodeService {

    public static final String QR_CODE_CACHE = "qr-codes";

    /**
     * Error correction M (15 % of the code may be lost — a table card gets creased, wet, laminated) rather than ZXing's default L: for
     * the guest link it is the same version, so each module prints as large (QrCodeServiceTest).
     */
    private static final Map<EncodeHintType, Object> HINTS = Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);

    /**
     * Generates a QR code image as a Base64 encoded string.
     * The result is cached to avoid re-generating the same QR code. The text never goes to the log: the wishes', the kiosk's and the
     * hosts' links are secrets, and whoever has one gets in.
     *
     * @param text   The content of the QR code (e.g., URL).
     * @param width  The width of the QR code image.
     * @param height The height of the QR code image.
     * @return A Base64 string representing the QR code image (PNG format), or an empty string if generation fails.
     */
    @Cacheable(QR_CODE_CACHE)
    public String generateQrCodeBase64(String text, int width, int height) {
        log.info("Generating a QR code of {} characters, {} x {} px", text.length(), width, height);
        try {
            QRCodeWriter qrCodeWriter = new QRCodeWriter();
            BitMatrix bitMatrix = qrCodeWriter.encode(text, BarcodeFormat.QR_CODE, width, height, HINTS);

            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(bitMatrix, "PNG", outputStream);

            byte[] qrCodeBytes = outputStream.toByteArray();
            return Base64.getEncoder().encodeToString(qrCodeBytes);

        } catch (WriterException | IOException e) {
            log.error("Error generating a QR code of {} characters", text.length(), e);
            return "";
        }
    }
}
