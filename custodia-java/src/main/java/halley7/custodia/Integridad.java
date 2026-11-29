package halley7.custodia;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
public final class Integridad {
 private Integridad() {}
 public static String hash(byte[] datos) {
  try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(datos)); }
  catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
 }
 public static boolean verificar(byte[] datos,String hash) { return hash(datos).equals(hash); }
 public static byte[] exigir(byte[] datos,String hash) {
  if(!verificar(datos,hash)) throw new IllegalStateException("Integridad comprometida");
  return datos;
 }
}
