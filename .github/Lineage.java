import com.android.apksig.SigningCertificateLineage;
import java.io.*; import java.security.*; import java.security.cert.*;
/** Prova firmata dalla chiave delle prime build che quella definitiva le subentra. Della nuova basta il certificato, che è pubblico. */
class Lineage {
    static SigningCertificateLineage.SignerConfig signer(PrivateKey k, X509Certificate c) { return new SigningCertificateLineage.SignerConfig.Builder(k, c).build(); }
    public static void main(String[] a) throws Exception {
        KeyStore old = KeyStore.getInstance(new File(a[0]), "android".toCharArray());
        X509Certificate next; try (InputStream i = new FileInputStream(a[1])) { next = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(i); }
        PrivateKey pk = (PrivateKey) old.getKey("androiddebugkey", "android".toCharArray());
        PrivateKey unused = KeyPairGenerator.getInstance("EC").generateKeyPair().getPrivate();
        new SigningCertificateLineage.Builder(signer(pk, (X509Certificate) old.getCertificate("androiddebugkey")), signer(unused, next)).build().writeToFile(new File(a[2]));
    }
}
