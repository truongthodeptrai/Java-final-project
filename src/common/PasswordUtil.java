package common;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Tiện ích băm (hash), xác thực mật khẩu bằng {@code PBKDF2WithHmacSHA256} kèm salt ngẫu nhiên,
 * và sinh mật khẩu ngẫu nhiên an toàn cho chức năng Quên mật khẩu (U3) / Đổi mật khẩu (U4, A1d).
 *
 * <p>Định dạng chuỗi hash lưu trong cột {@code users.password_hash}:
 * <pre>{@code
 * PBKDF2$<iterations>$<base64_salt>$<base64_hash>
 * }</pre>
 * Ví dụ: {@code PBKDF2$65536$<16-byte-salt-base64>$<32-byte-hash-base64>}.
 */
public final class PasswordUtil {

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String FORMAT_PREFIX = "PBKDF2";
    private static final int DEFAULT_ITERATIONS = 65536;
    private static final int SALT_LENGTH_BYTES = 16;
    private static final int KEY_LENGTH_BITS = 256;

    // Bộ ký tự rõ ràng, tránh các ký tự dễ nhầm lẫn (0, O, 1, l, I) khi người dùng nhập từ email
    private static final String UPPER_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String LOWER_CHARS = "abcdefghijkmnopqrstuvwxyz";
    private static final String DIGIT_CHARS = "23456789";
    private static final String SPECIAL_CHARS = "@#$%&*!?";
    private static final String ALL_PASSWORD_CHARS = UPPER_CHARS + LOWER_CHARS + DIGIT_CHARS + SPECIAL_CHARS;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private PasswordUtil() {
        // Utility class
    }

    /**
     * Băm mật khẩu dạng thô thành chuỗi an toàn dùng {@code PBKDF2WithHmacSHA256} và salt 128-bit ngẫu nhiên.
     *
     * @param rawPassword mật khẩu người dùng nhập (không được {@code null} hoặc rỗng).
     * @return chuỗi hash theo định dạng {@code PBKDF2$65536$<base64_salt>$<base64_hash>}.
     * @throws IllegalArgumentException nếu mật khẩu {@code null} hoặc rỗng.
     * @throws IllegalStateException    nếu môi trường JVM không hỗ trợ thuật toán PBKDF2.
     */
    public static String hashPassword(String rawPassword) {
        if (rawPassword == null || rawPassword.isEmpty()) {
            throw new IllegalArgumentException("Mật khẩu không được để trống.");
        }

        byte[] salt = new byte[SALT_LENGTH_BYTES];
        SECURE_RANDOM.nextBytes(salt);

        byte[] hash = deriveHash(rawPassword.toCharArray(), salt, DEFAULT_ITERATIONS, KEY_LENGTH_BITS);
        String saltBase64 = Base64.getEncoder().encodeToString(salt);
        String hashBase64 = Base64.getEncoder().encodeToString(hash);

        return FORMAT_PREFIX + "$" + DEFAULT_ITERATIONS + "$" + saltBase64 + "$" + hashBase64;
    }

    /**
     * Kiểm tra mật khẩu người dùng nhập có khớp với chuỗi hash lưu trong cơ sở dữ liệu hay không.
     * Sử dụng so sánh hằng thời gian ({@link MessageDigest#isEqual}) để chống tấn công timing attack.
     *
     * @param rawPassword mật khẩu thô cần kiểm tra.
     * @param storedHash  chuỗi hash lưu trong cột {@code users.password_hash}.
     * @return {@code true} nếu mật khẩu khớp; {@code false} nếu sai hoặc dữ liệu không hợp lệ.
     */
    public static boolean verifyPassword(String rawPassword, String storedHash) {
        if (rawPassword == null || rawPassword.isEmpty() || storedHash == null || storedHash.isEmpty()) {
            return false;
        }

        String[] parts = storedHash.split("\\$");
        if (parts.length != 4 || !FORMAT_PREFIX.equals(parts[0])) {
            return false;
        }

        try {
            int iterations = Integer.parseInt(parts[1]);
            if (iterations <= 0) {
                return false;
            }
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expectedHash = Base64.getDecoder().decode(parts[3]);
            if (salt.length == 0 || expectedHash.length == 0) {
                return false;
            }

            byte[] actualHash = deriveHash(
                    rawPassword.toCharArray(),
                    salt,
                    iterations,
                    expectedHash.length * 8
            );
            return MessageDigest.isEqual(expectedHash, actualHash);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Sinh mật khẩu ngẫu nhiên mạnh bằng {@link SecureRandom}.
     * Khi {@code length >= 4}, mật khẩu luôn chứa tối thiểu 1 chữ hoa, 1 chữ thường, 1 chữ số và 1 ký tự đặc biệt.
     *
     * @param length độ dài mật khẩu mong muốn (khuyến nghị từ 10–12 ký tự; phải {@code >= 1}).
     * @return chuỗi mật khẩu ngẫu nhiên.
     * @throws IllegalArgumentException nếu {@code length < 1}.
     */
    public static String generateRandomPassword(int length) {
        if (length < 1) {
            throw new IllegalArgumentException("Độ dài mật khẩu phải lớn hơn hoặc bằng 1.");
        }

        char[] chars = new char[length];
        int index = 0;

        if (length >= 4) {
            chars[index++] = randomChar(UPPER_CHARS);
            chars[index++] = randomChar(LOWER_CHARS);
            chars[index++] = randomChar(DIGIT_CHARS);
            chars[index++] = randomChar(SPECIAL_CHARS);
        }

        while (index < length) {
            chars[index++] = randomChar(ALL_PASSWORD_CHARS);
        }

        // Trộn ngẫu nhiên Fisher-Yates để vị trí các nhóm ký tự không thể đoán trước
        for (int i = chars.length - 1; i > 0; i--) {
            int j = SECURE_RANDOM.nextInt(i + 1);
            char tmp = chars[i];
            chars[i] = chars[j];
            chars[j] = tmp;
        }

        return new String(chars);
    }

    private static char randomChar(String alphabet) {
        return alphabet.charAt(SECURE_RANDOM.nextInt(alphabet.length()));
    }

    private static byte[] deriveHash(char[] password, byte[] salt, int iterations, int keyLengthBits) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, keyLengthBits);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance(ALGORITHM);
            return skf.generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Lỗi khi băm mật khẩu bằng " + ALGORITHM, e);
        } finally {
            spec.clearPassword();
        }
    }
}
