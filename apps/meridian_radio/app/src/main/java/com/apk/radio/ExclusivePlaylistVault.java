package com.apk.radio;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Lưu liên kết danh sách kênh độc quyền ở dạng mã hóa AES-256-GCM + PBKDF2WithHmacSHA256.
 * Không chứa URL gốc dạng chữ rõ trong mã nguồn hay SharedPreferences.
 */
final class ExclusivePlaylistVault {
    private static final int ITERATIONS = 100000;
    private static final int KEY_BITS = 256;
    private static final int GCM_TAG_BITS = 128;

    private static final String SALT_B64 = "zJy/+7d2z9VV8vOJZ9YgUg==";
    private static final String IV_B64 = "yISb6FGCQLZ924YD";
    private static final String CIPHER_B64 = "eODSim2ekLo41YnEsQJu3wriIp2HTEf5g4xhreZmvqQGBveva1SNxWva1tRbTPA4MZQ5oEArYKqxW2GttmM3";

    private ExclusivePlaylistVault() {}

    /** Giải mã liên kết ngay trong RAM bằng mật khẩu. Trả về null nếu sai mật khẩu. */
    static String decryptUrl(String password) {
        if (password == null || password.isEmpty()) return null;
        char[] chars = password.toCharArray();
        byte[] keyBytes = null;
        try {
            byte[] salt = Base64.getDecoder().decode(SALT_B64);
            byte[] iv = Base64.getDecoder().decode(IV_B64);
            byte[] cipherText = Base64.getDecoder().decode(CIPHER_B64);

            PBEKeySpec spec = new PBEKeySpec(chars, salt, ITERATIONS, KEY_BITS);
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            keyBytes = skf.generateSecret(spec).getEncoded();
            spec.clearPassword();

            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plain = cipher.doFinal(cipherText);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        } finally {
            Arrays.fill(chars, '\0');
            if (keyBytes != null) Arrays.fill(keyBytes, (byte) 0);
        }
    }
}
