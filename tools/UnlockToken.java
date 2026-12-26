import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * Issues tokens that unlock the paid features in builds from outside Google Play.
 *
 *   java tools/UnlockToken.java new-key              makes the private key and puts its public half into the app
 *   java tools/UnlockToken.java issue ABCD-EFGH-…    prints the token for the installation code that a user sends you
 *
 * The private key is kept in your home folder (.network-tools/unlock-key.pem) and never belongs into the repository: whoever
 * has it can issue tokens, and without it nobody can. Keep a copy of it somewhere safe. A new key makes all earlier tokens useless.
 */
public class UnlockToken {
    private static final Path KEY = Paths.get(System.getProperty("user.home"), ".network-tools", "unlock-key.pem");
    private static final Path APP = Paths.get("app/src/main/java/io/github/tamilselvanmsr/networktools/core/unlock/Unlock.kt");
    private static final String LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("new-key")) newKey();
        else if (args.length == 2 && args[0].equals("issue")) issue(args[1]);
        else {
            System.err.println("Usage: java tools/UnlockToken.java new-key | issue <installation code>");
            System.exit(2);
        }
    }

    private static void newKey() throws Exception {
        if (Files.exists(KEY)) fail("There is a key already: " + KEY + "\nTokens made with it would stop working. Move it away first if you really want a new one.");
        if (!Files.exists(APP)) fail("Run this from the project's folder.");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair pair = generator.generateKeyPair();
        Files.createDirectories(KEY.getParent());
        String text = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(pair.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
        Files.write(KEY, text.getBytes(StandardCharsets.US_ASCII), StandardOpenOption.CREATE_NEW);
        String source = new String(Files.readAllBytes(APP), StandardCharsets.UTF_8);
        String key = Base64.getEncoder().encodeToString(((ECPublicKey) pair.getPublic()).getEncoded());
        String changed = source.replaceFirst("PUBLIC_KEY = \"[^\"]*\"", "PUBLIC_KEY = \"" + key + "\"");
        if (changed.equals(source)) fail("Could not find PUBLIC_KEY in " + APP + ". Put this there: " + key);
        Files.write(APP, changed.getBytes(StandardCharsets.UTF_8));
        System.out.println("Private key: " + KEY + "\nThe app now accepts tokens made with it.");
    }

    private static void issue(String code) throws Exception {
        StringBuilder clean = new StringBuilder();
        for (char letter : code.toUpperCase().toCharArray()) if (LETTERS.indexOf(letter) >= 0) clean.append(letter);
        if (clean.length() != 16) fail("An installation code has 16 letters and digits, such as ABCD-EFGH-JKLM-NPQR.");
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(privateKey());
        signature.update(("NetworkTools unlock 1|" + clean).getBytes(StandardCharsets.UTF_8));
        System.out.println("NT1." + Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign()));
    }

    private static PrivateKey privateKey() throws Exception {
        if (!Files.exists(KEY)) fail("There is no key at " + KEY + ". Make one with new-key, or put your copy back.");
        String text = new String(Files.readAllBytes(KEY), StandardCharsets.US_ASCII).replaceAll("-----[A-Z ]+-----", "");
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(Base64.getMimeDecoder().decode(text)));
    }

    private static void fail(String message) {
        System.err.println(message);
        System.exit(1);
    }
}
