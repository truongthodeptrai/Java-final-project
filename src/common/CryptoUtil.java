package common;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * Tiện ích mật mã cho tính năng Mã hóa đầu cuối nhóm chat — Group E2EE (U12g).
 *
 * <p>Kiến trúc mật mã chuẩn (tương tự mô hình bọc khóa nhóm trên Facebook Messenger):
 * <ul>
 *   <li><b>Khóa định danh người dùng (RSA-2048):</b> Sinh khi đăng ký (U1).
 *       {@code PublicKey} lưu dạng Base64 X.509 vào {@code users.public_key};
 *       {@code PrivateKey} được mã hóa bằng khóa AES-256 dẫn xuất từ mật khẩu user (PBKDF2WithHmacSHA256)
 *       rồi lưu vào {@code users.encrypted_private_key} và {@code users.private_key_salt}.</li>
 *   <li><b>Khóa phiên nhóm (AES-256-GCM):</b> Mỗi nhóm E2EE có một khóa đối xứng AES-256 được bọc riêng
 *       cho từng thành viên bằng {@code RSA/ECB/OAEPWithSHA-256AndMGF1Padding} lưu trong bảng {@code group_keys}.
 *       Khi xóa thành viên, Admin sinh khóa nhóm mới ({@code key_version + 1}) và chỉ phân phối cho các thành viên còn lại.</li>
 *   <li><b>Mã hóa tin nhắn:</b> Mỗi tin nhắn dùng một IV 96-bit (12 byte) ngẫu nhiên duy nhất với {@code AES/GCM/NoPadding}
 *       (authentication tag 128-bit); lưu {@code content} (ciphertext Base64) và {@code iv} (IV Base64) vào bảng {@code messages}.</li>
 * </ul>
 */
public final class CryptoUtil {

    private static final String RSA_ALGORITHM = "RSA";
    private static final int RSA_KEY_SIZE_BITS = 2048;
    private static final String RSA_OAEP_TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
    private static final OAEPParameterSpec RSA_OAEP_SPEC = new OAEPParameterSpec(
            "SHA-256",
            "MGF1",
            MGF1ParameterSpec.SHA256,
            PSource.PSpecified.DEFAULT
    );

    private static final String AES_ALGORITHM = "AES";
    private static final int AES_KEY_SIZE_BITS = 256;
    private static final String AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;

    private static final String PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int PBKDF2_ITERATIONS = 65536;
    private static final int PBKDF2_SALT_BYTES = 16;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private CryptoUtil() {
        // Utility class
    }

    /**
     * Kết quả mã hóa tin nhắn bằng AES-256-GCM gồm bản mã Base64 và IV Base64
     * (tương ứng 2 cột {@code messages.content} và {@code messages.iv}).
     */
    public static final class EncryptedPayload {
        private final String ciphertext;
        private final String iv;

        public EncryptedPayload(String ciphertext, String iv) {
            this.ciphertext = ciphertext;
            this.iv = iv;
        }

        /** @return Chuỗi ciphertext (kèm GCM auth tag) dạng Base64 để lưu vào {@code messages.content}. */
        public String getCiphertext() {
            return ciphertext;
        }

        /** @return Chuỗi IV 12-byte dạng Base64 để lưu vào {@code messages.iv}. */
        public String getIv() {
            return iv;
        }
    }

    /**
     * Kết quả bảo vệ RSA Private Key bằng mật khẩu người dùng
     * (tương ứng 2 cột {@code users.encrypted_private_key} và {@code users.private_key_salt}).
     */
    public static final class ProtectedPrivateKey {
        private final String encryptedPrivateKey;
        private final String salt;

        public ProtectedPrivateKey(String encryptedPrivateKey, String salt) {
            this.encryptedPrivateKey = encryptedPrivateKey;
            this.salt = salt;
        }

        /** @return Chuỗi Base64 chứa {@code IV(12 bytes) || AES-GCM ciphertext(PKCS#8 PrivateKey)}. */
        public String getEncryptedPrivateKey() {
            return encryptedPrivateKey;
        }

        /** @return Chuỗi Base64 của salt 16-byte dùng cho PBKDF2. */
        public String getSalt() {
            return salt;
        }
    }

    // =========================================================================
    // 1. RSA-2048: Sinh cặp khóa & chuyển đổi Base64
    // =========================================================================

    /**
     * Sinh một cặp khóa bất đối xứng {@code RSA-2048} mới cho người dùng.
     *
     * @return {@link KeyPair} chứa {@link PublicKey} và {@link PrivateKey}.
     * @throws GeneralSecurityException nếu JVM không hỗ trợ sinh khóa RSA-2048.
     */
    public static KeyPair generateRsaKeyPair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(RSA_ALGORITHM);
        generator.initialize(RSA_KEY_SIZE_BITS, SECURE_RANDOM);
        return generator.generateKeyPair();
    }

    /**
     * Mã hóa {@link PublicKey} sang chuỗi Base64 chuẩn X.509 để lưu vào cột {@code users.public_key}.
     *
     * @param publicKey khóa công khai RSA.
     * @return chuỗi Base64 X.509.
     */
    public static String encodePublicKey(PublicKey publicKey) {
        if (publicKey == null) {
            throw new IllegalArgumentException("PublicKey không được null.");
        }
        return Base64.getEncoder().encodeToString(publicKey.getEncoded());
    }

    /**
     * Khôi phục {@link PublicKey} từ chuỗi Base64 lưu trong cột {@code users.public_key}.
     *
     * @param base64PublicKey chuỗi Base64 X.509.
     * @return đối tượng {@link PublicKey}.
     * @throws GeneralSecurityException nếu dữ liệu khóa không hợp lệ.
     */
    public static PublicKey decodePublicKey(String base64PublicKey) throws GeneralSecurityException {
        if (base64PublicKey == null || base64PublicKey.isBlank()) {
            throw new IllegalArgumentException("Chuỗi PublicKey Base64 không được rỗng.");
        }
        byte[] keyBytes = Base64.getDecoder().decode(base64PublicKey.trim());
        X509EncodedKeySpec spec = new X509EncodedKeySpec(keyBytes);
        return KeyFactory.getInstance(RSA_ALGORITHM).generatePublic(spec);
    }

    /**
     * Mã hóa {@link PrivateKey} sang chuỗi Base64 chuẩn PKCS#8.
     *
     * @param privateKey khóa bí mật RSA.
     * @return chuỗi Base64 PKCS#8.
     */
    public static String encodePrivateKey(PrivateKey privateKey) {
        if (privateKey == null) {
            throw new IllegalArgumentException("PrivateKey không được null.");
        }
        return Base64.getEncoder().encodeToString(privateKey.getEncoded());
    }

    /**
     * Khôi phục {@link PrivateKey} từ chuỗi Base64 chuẩn PKCS#8.
     *
     * @param base64PrivateKey chuỗi Base64 PKCS#8.
     * @return đối tượng {@link PrivateKey}.
     * @throws GeneralSecurityException nếu dữ liệu khóa không hợp lệ.
     */
    public static PrivateKey decodePrivateKey(String base64PrivateKey) throws GeneralSecurityException {
        if (base64PrivateKey == null || base64PrivateKey.isBlank()) {
            throw new IllegalArgumentException("Chuỗi PrivateKey Base64 không được rỗng.");
        }
        byte[] keyBytes = Base64.getDecoder().decode(base64PrivateKey.trim());
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
        return KeyFactory.getInstance(RSA_ALGORITHM).generatePrivate(spec);
    }

    // =========================================================================
    // 2. Mã hóa / Giải mã Private Key theo mật khẩu người dùng (U1, U4, U5)
    // =========================================================================

    /**
     * Mã hóa {@link PrivateKey} bằng khóa AES-256 dẫn xuất từ mật khẩu người dùng (PBKDF2WithHmacSHA256)
     * với salt ngẫu nhiên 16-byte và IV ngẫu nhiên 12-byte.
     *
     * @param privateKey   khóa bí mật RSA cần bảo vệ.
     * @param userPassword mật khẩu đăng nhập dạng thô của người dùng.
     * @return {@link ProtectedPrivateKey} chứa {@code encryptedPrivateKey} (Base64) và {@code salt} (Base64).
     * @throws GeneralSecurityException nếu xảy ra lỗi mã hóa.
     */
    public static ProtectedPrivateKey encryptPrivateKey(PrivateKey privateKey, String userPassword)
            throws GeneralSecurityException {
        if (privateKey == null) {
            throw new IllegalArgumentException("PrivateKey không được null.");
        }
        if (userPassword == null || userPassword.isEmpty()) {
            throw new IllegalArgumentException("Mật khẩu người dùng không được để trống.");
        }

        byte[] salt = new byte[PBKDF2_SALT_BYTES];
        SECURE_RANDOM.nextBytes(salt);

        byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
        SECURE_RANDOM.nextBytes(iv);

        SecretKey wrappingKey = deriveAesKeyFromPassword(userPassword, salt);
        byte[] privateKeyBytes = privateKey.getEncoded();
        try {
            Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, wrappingKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(privateKeyBytes);

            // Ghép IV (12 byte) + ciphertext để lưu gọn trong 1 cột encrypted_private_key
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);

            return new ProtectedPrivateKey(
                    Base64.getEncoder().encodeToString(combined),
                    Base64.getEncoder().encodeToString(salt)
            );
        } finally {
            Arrays.fill(privateKeyBytes, (byte) 0);
        }
    }

    /**
     * Giải mã {@link PrivateKey} từ cột {@code users.encrypted_private_key} và {@code users.private_key_salt}
     * bằng mật khẩu người dùng khi đăng nhập (U5).
     *
     * @param encryptedPrivateKeyBase64 chuỗi Base64 chứa {@code IV || ciphertext}.
     * @param saltBase64                chuỗi Base64 chứa salt PBKDF2.
     * @param userPassword              mật khẩu đăng nhập dạng thô của người dùng.
     * @return đối tượng {@link PrivateKey} đã mở khóa để dùng trong phiên làm việc.
     * @throws GeneralSecurityException nếu sai mật khẩu (GCM tag không khớp) hoặc dữ liệu bị hỏng.
     */
    public static PrivateKey decryptPrivateKey(
            String encryptedPrivateKeyBase64,
            String saltBase64,
            String userPassword
    ) throws GeneralSecurityException {
        if (encryptedPrivateKeyBase64 == null || encryptedPrivateKeyBase64.isBlank()
                || saltBase64 == null || saltBase64.isBlank()) {
            throw new IllegalArgumentException("Thiếu dữ liệu encryptedPrivateKey hoặc salt để giải mã.");
        }
        if (userPassword == null || userPassword.isEmpty()) {
            throw new IllegalArgumentException("Mật khẩu người dùng không được để trống.");
        }

        byte[] combined = Base64.getDecoder().decode(encryptedPrivateKeyBase64.trim());
        byte[] salt = Base64.getDecoder().decode(saltBase64.trim());
        if (combined.length <= GCM_IV_LENGTH_BYTES) {
            throw new GeneralSecurityException("Dữ liệu khóa bí mật đã mã hóa không hợp lệ.");
        }

        byte[] iv = Arrays.copyOfRange(combined, 0, GCM_IV_LENGTH_BYTES);
        byte[] ciphertext = Arrays.copyOfRange(combined, GCM_IV_LENGTH_BYTES, combined.length);

        SecretKey wrappingKey = deriveAesKeyFromPassword(userPassword, salt);
        Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
        byte[] decryptedPkcs8 = cipher.doFinal(ciphertext);
        try {
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(decryptedPkcs8);
            return KeyFactory.getInstance(RSA_ALGORITHM).generatePrivate(spec);
        } finally {
            Arrays.fill(decryptedPkcs8, (byte) 0);
        }
    }

    /**
     * Mã hóa lại {@link PrivateKey} bằng mật khẩu mới (tiện ích dùng khi đổi mật khẩu ở U4).
     *
     * @param privateKey  khóa bí mật đã được mở khóa trong phiên hiện tại.
     * @param newPassword mật khẩu mới của người dùng.
     * @return {@link ProtectedPrivateKey} mới với salt và IV mới.
     * @throws GeneralSecurityException nếu xảy ra lỗi mã hóa.
     */
    public static ProtectedPrivateKey reEncryptPrivateKey(PrivateKey privateKey, String newPassword)
            throws GeneralSecurityException {
        return encryptPrivateKey(privateKey, newPassword);
    }

    // =========================================================================
    // 3. Khóa nhóm AES-256: Sinh khóa, bọc (Wrap) và mở khóa (Unwrap) bằng RSA
    // =========================================================================

    /**
     * Sinh khóa đối xứng {@code AES-256} ngẫu nhiên mới cho một nhóm chat mã hóa (U12g)
     * hoặc khi xoay khóa ({@code key_version + 1}) sau khi xóa thành viên.
     *
     * @return {@link SecretKey} AES 256-bit.
     * @throws GeneralSecurityException nếu JVM không hỗ trợ AES-256.
     */
    public static SecretKey generateAesGroupKey() throws GeneralSecurityException {
        KeyGenerator keyGen = KeyGenerator.getInstance(AES_ALGORITHM);
        keyGen.init(AES_KEY_SIZE_BITS, SECURE_RANDOM);
        return keyGen.generateKey();
    }

    /**
     * Bọc (mã hóa) khóa nhóm {@code AES-256} bằng {@link PublicKey} RSA-2048 của từng thành viên
     * để lưu vào cột {@code group_keys.encrypted_group_key}.
     *
     * @param groupKey        khóa AES-256 của nhóm.
     * @param memberPublicKey khóa công khai RSA của thành viên.
     * @return chuỗi Base64 của khóa nhóm đã được bọc bằng RSA-OAEP-SHA256.
     * @throws GeneralSecurityException nếu lỗi mã hóa RSA.
     */
    public static String wrapGroupKey(SecretKey groupKey, PublicKey memberPublicKey)
            throws GeneralSecurityException {
        if (groupKey == null || memberPublicKey == null) {
            throw new IllegalArgumentException("GroupKey và memberPublicKey không được null.");
        }
        Cipher cipher = Cipher.getInstance(RSA_OAEP_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, memberPublicKey, RSA_OAEP_SPEC);
        byte[] wrapped = cipher.doFinal(groupKey.getEncoded());
        return Base64.getEncoder().encodeToString(wrapped);
    }

    /**
     * Phiên bản tiện lợi bọc khóa nhóm {@code AES-256} trực tiếp bằng chuỗi {@code public_key} Base64 từ DB.
     *
     * @param groupKey              khóa AES-256 của nhóm.
     * @param memberPublicKeyBase64 chuỗi Base64 X.509 lấy từ cột {@code users.public_key}.
     * @return chuỗi Base64 của khóa nhóm đã được bọc.
     * @throws GeneralSecurityException nếu PublicKey không hợp lệ hoặc lỗi mã hóa RSA.
     */
    public static String wrapGroupKey(SecretKey groupKey, String memberPublicKeyBase64)
            throws GeneralSecurityException {
        PublicKey publicKey = decodePublicKey(memberPublicKeyBase64);
        return wrapGroupKey(groupKey, publicKey);
    }

    /**
     * Mở khóa (giải mã) khóa nhóm {@code AES-256} từ cột {@code group_keys.encrypted_group_key}
     * bằng {@link PrivateKey} RSA của người dùng hiện tại.
     *
     * @param encryptedGroupKeyBase64 chuỗi Base64 của khóa nhóm đã bọc.
     * @param memberPrivateKey        khóa bí mật RSA của người dùng.
     * @return đối tượng {@link SecretKey} AES-256 của nhóm.
     * @throws GeneralSecurityException nếu khóa không đúng người nhận hoặc dữ liệu bị hỏng.
     */
    public static SecretKey unwrapGroupKey(String encryptedGroupKeyBase64, PrivateKey memberPrivateKey)
            throws GeneralSecurityException {
        if (encryptedGroupKeyBase64 == null || encryptedGroupKeyBase64.isBlank()) {
            throw new IllegalArgumentException("Chuỗi encryptedGroupKey không được rỗng.");
        }
        if (memberPrivateKey == null) {
            throw new IllegalArgumentException("PrivateKey không được null.");
        }

        byte[] wrappedBytes = Base64.getDecoder().decode(encryptedGroupKeyBase64.trim());
        Cipher cipher = Cipher.getInstance(RSA_OAEP_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, memberPrivateKey, RSA_OAEP_SPEC);
        byte[] aesKeyBytes = cipher.doFinal(wrappedBytes);
        return new SecretKeySpec(aesKeyBytes, AES_ALGORITHM);
    }

    // =========================================================================
    // 4. Mã hóa / Giải mã tin nhắn bằng AES-256-GCM kèm IV Base64
    // =========================================================================

    /**
     * Mã hóa nội dung tin nhắn UTF-8 bằng {@code AES-256-GCM} với IV 12-byte ngẫu nhiên.
     *
     * @param plaintext nội dung tin nhắn rõ (hỗ trợ đầy đủ tiếng Việt và emoji UTF-8).
     * @param groupKey  khóa đối xứng AES-256 của nhóm.
     * @return {@link EncryptedPayload} chứa ciphertext Base64 và IV Base64.
     * @throws GeneralSecurityException nếu lỗi mã hóa AES-GCM.
     */
    public static EncryptedPayload encryptMessage(String plaintext, SecretKey groupKey)
            throws GeneralSecurityException {
        if (plaintext == null) {
            throw new IllegalArgumentException("Nội dung tin nhắn không được null.");
        }
        if (groupKey == null) {
            throw new IllegalArgumentException("Khóa nhóm AES không được null.");
        }

        byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
        SECURE_RANDOM.nextBytes(iv);

        Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, groupKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
        byte[] ciphertextBytes = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

        return new EncryptedPayload(
                Base64.getEncoder().encodeToString(ciphertextBytes),
                Base64.getEncoder().encodeToString(iv)
        );
    }

    /**
     * Giải mã tin nhắn từ ciphertext Base64 và IV Base64 bằng khóa nhóm {@code AES-256-GCM}.
     *
     * @param ciphertextBase64 chuỗi bản mã Base64 lưu ở {@code messages.content}.
     * @param ivBase64         chuỗi IV Base64 lưu ở {@code messages.iv}.
     * @param groupKey         khóa đối xứng AES-256 tương ứng với {@code messages.key_version}.
     * @return nội dung tin nhắn gốc dạng UTF-8.
     * @throws GeneralSecurityException nếu sai khóa, sai IV hoặc tin nhắn đã bị sửa đổi (tag không khớp).
     */
    public static String decryptMessage(String ciphertextBase64, String ivBase64, SecretKey groupKey)
            throws GeneralSecurityException {
        if (ciphertextBase64 == null || ciphertextBase64.isBlank()
                || ivBase64 == null || ivBase64.isBlank()) {
            throw new IllegalArgumentException("Ciphertext và IV không được rỗng.");
        }
        if (groupKey == null) {
            throw new IllegalArgumentException("Khóa nhóm AES không được null.");
        }

        byte[] ciphertextBytes = Base64.getDecoder().decode(ciphertextBase64.trim());
        byte[] ivBytes = Base64.getDecoder().decode(ivBase64.trim());

        Cipher cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, groupKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, ivBytes));
        byte[] plaintextBytes = cipher.doFinal(ciphertextBytes);

        return new String(plaintextBytes, StandardCharsets.UTF_8);
    }

    /**
     * Phiên bản tiện lợi giải mã trực tiếp từ {@link EncryptedPayload}.
     *
     * @param payload  gói dữ liệu đã mã hóa.
     * @param groupKey khóa đối xứng AES-256 của nhóm.
     * @return nội dung tin nhắn gốc dạng UTF-8.
     * @throws GeneralSecurityException nếu giải mã thất bại.
     */
    public static String decryptMessage(EncryptedPayload payload, SecretKey groupKey)
            throws GeneralSecurityException {
        if (payload == null) {
            throw new IllegalArgumentException("EncryptedPayload không được null.");
        }
        return decryptMessage(payload.getCiphertext(), payload.getIv(), groupKey);
    }

    // =========================================================================
    // Helper nội bộ
    // =========================================================================

    private static SecretKey deriveAesKeyFromPassword(String password, byte[] salt)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, AES_KEY_SIZE_BITS);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM);
            byte[] keyBytes = skf.generateSecret(spec).getEncoded();
            return new SecretKeySpec(keyBytes, AES_ALGORITHM);
        } finally {
            spec.clearPassword();
        }
    }
}
