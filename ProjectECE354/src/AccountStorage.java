import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class AccountStorage {
    private static final int ITERATIONS = 600_000;
    private final Path file;

    public AccountStorage() {
        this(Path.of(System.getProperty("user.home"), ".quiz-assistant", "accounts.properties"));
    }

    AccountStorage(Path file) {
        this.file = file.toAbsolutePath();
    }

    public User signUp(String username, char[] password, String role, User previousProfile) throws IOException {
        String key = usernameKey(username);
        if (password.length < 8 || password.length > 256) {
            throw new IllegalArgumentException("Use a password with 8 to 256 characters.");
        }
        if (!"student".equals(role) && !"teacher".equals(role)) {
            throw new IllegalArgumentException("Choose Student or Teacher.");
        }

        Properties accounts = load();
        if (accounts.containsKey(key)) {
            throw new IllegalArgumentException("That username is already in use.");
        }

        String id = previousProfile == null ? UUID.randomUUID().toString() : previousProfile.getUserId();
        if (previousProfile != null) {
            if (accounts.values().stream().map(value -> decode((String) value))
                    .anyMatch(account -> account[0].equals(id))) {
                throw new IllegalArgumentException("This old profile already has a login.");
            }
            role = previousProfile.getRole();
        }

        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String name = username.trim();
        Base64.Encoder encoder = Base64.getEncoder();
        accounts.setProperty(key, String.join(":", id, name, role,
                encoder.encodeToString(salt), encoder.encodeToString(hash(password, salt))));
        save(accounts);
        return new User(id, name, role);
    }

    public boolean isClaimed(User profile) throws IOException {
        return load().values().stream().map(value -> decode((String) value))
                .anyMatch(account -> account[0].equals(profile.getUserId()));
    }

    public User logIn(String username, char[] password) throws IOException {
        String value = load().getProperty(usernameKey(username));
        if (value == null || password.length > 256) return null;

        try {
            String[] account = decode(value);
            Base64.Decoder decoder = Base64.getDecoder();
            byte[] actual = hash(password, decoder.decode(account[3]));
            try {
                if (!MessageDigest.isEqual(decoder.decode(account[4]), actual)) return null;
            } finally {
                Arrays.fill(actual, (byte) 0);
            }
            return new User(account[0], account[1], account[2]);
        } catch (IllegalArgumentException ex) {
            throw new IOException("The local account file contains an invalid account.", ex);
        }
    }

    private String usernameKey(String username) {
        String name = username.trim();
        if (!name.matches("[A-Za-z0-9_.-]{3,32}")) {
            throw new IllegalArgumentException("Use 3 to 32 letters, numbers, dots, underscores, or hyphens.");
        }
        return name.toLowerCase(Locale.ROOT);
    }

    private String[] decode(String value) {
        String[] fields = value.split(":", -1);
        if (fields.length != 5 || fields[0].isBlank() || fields[1].isBlank()
                || (!"student".equals(fields[2]) && !"teacher".equals(fields[2]))) {
            throw new IllegalArgumentException("The local account file contains an invalid account.");
        }
        return fields;
    }

    private byte[] hash(char[] password, byte[] salt) throws IOException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException ex) {
            throw new IOException("Password verification is unavailable.", ex);
        } finally {
            spec.clearPassword();
        }
    }

    private Properties load() throws IOException {
        Properties accounts = new Properties();
        if (Files.notExists(file)) return accounts;

        try (var input = Files.newInputStream(file)) {
            accounts.load(input);
            for (Object value : accounts.values()) decode((String) value);
        } catch (IllegalArgumentException ex) {
            throw new IOException("The local account file could not be read.", ex);
        }
        return accounts;
    }

    private void save(Properties accounts) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "accounts-", ".tmp");
        try {
            try (var output = Files.newOutputStream(temp)) {
                accounts.store(output, "Quiz Maker local accounts");
            }
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}