package halley7.custodia;
import java.sql.*;
import java.util.*;
public final class Custodia {
 @FunctionalInterface public interface Conexion { Connection abrir() throws SQLException; }
 @FunctionalInterface public interface Motor { byte[] ejecutar(byte[] evidencia, byte[] motor, byte[] pregunta) throws Exception; }
 public record Registro(String id,String originalId,byte[] contenido,String autor,String motivo,Timestamp fecha) {}
 public record Reconstruccion(byte[] respuestaOriginal,byte[] respuestaRecalculada,boolean identica) {}
 private final Conexion conexiones;
 public Custodia(Conexion conexiones) { this.conexiones=Objects.requireNonNull(conexiones); }
 private static String id(){return UUID.randomUUID().toString();}
 private static String texto(String s){if(s==null||s.isBlank())throw new IllegalArgumentException("Texto obligatorio");return s;}
 public String original(byte[] contenido,String autor) throws SQLException {return guardar(null,contenido,autor,"Original");}
 public String corregir(String original,byte[] contenido,String autor,String motivo) throws SQLException {
  Registro r=consultar(original); if(r.originalId()!=null)throw new IllegalArgumentException("Debe referenciar el original");
  return guardar(original,contenido,autor,texto(motivo));
 }
 private String guardar(String original,byte[] contenido,String autor,String motivo)throws SQLException{
  String id=id(); byte[] copia=contenido.clone();
  try(Connection c=conexiones.abrir();PreparedStatement p=c.prepareStatement("INSERT INTO c5_evidencia(id,original_id,contenido,sha,autor,motivo) VALUES(?,?,?,?,?,?)")){
   p.setString(1,id);p.setString(2,original);p.setBytes(3,copia);p.setString(4,Integridad.hash(copia));p.setString(5,texto(autor));p.setString(6,motivo);p.executeUpdate();
  }return id;
 }
 private Registro leer(ResultSet r)throws SQLException{return new Registro(r.getString("id"),r.getString("original_id"),Integridad.exigir(r.getBytes("contenido"),r.getString("sha")),r.getString("autor"),r.getString("motivo"),r.getTimestamp("creado"));}
 public Registro consultar(String id)throws SQLException{
  try(Connection c=conexiones.abrir();PreparedStatement p=c.prepareStatement("SELECT * FROM c5_evidencia WHERE id=?")){p.setString(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())throw new NoSuchElementException(id);return leer(r);}}
 }
 public List<Registro> correcciones(String original)throws SQLException{
  List<Registro> lista=new ArrayList<>();try(Connection c=conexiones.abrir();PreparedStatement p=c.prepareStatement("SELECT * FROM c5_evidencia WHERE original_id=? ORDER BY creado,id")){p.setString(1,original);try(ResultSet r=p.executeQuery()){while(r.next())lista.add(leer(r));}}return List.copyOf(lista);
 }
 public String version(byte[] evidencia,byte[] motor)throws SQLException{
  String id=id();byte[] e=evidencia.clone(),m=motor.clone();try(Connection c=conexiones.abrir();PreparedStatement p=c.prepareStatement("INSERT INTO c5_version(id,evidencia,sha,motor,motor_sha) VALUES(?,?,?,?,?)")){p.setString(1,id);p.setBytes(2,e);p.setString(3,Integridad.hash(e));p.setBytes(4,m);p.setString(5,Integridad.hash(m));p.executeUpdate();}return id;
 }
 private byte[][] cargarVersion(String id)throws SQLException{
  try(Connection c=conexiones.abrir();PreparedStatement p=c.prepareStatement("SELECT * FROM c5_version WHERE id=?")){p.setString(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())throw new NoSuchElementException(id);return new byte[][]{Integridad.exigir(r.getBytes("evidencia"),r.getString("sha")),Integridad.exigir(r.getBytes("motor"),r.getString("motor_sha"))};}}
 }
 public String ejecutar(String version,String investigador,byte[] pregunta,Motor motor)throws Exception{
  byte[][] v=cargarVersion(version);byte[] q=pregunta.clone();byte[] a=motor.ejecutar(v[0],v[1],q.clone()).clone();String id=id();
  try(Connection c=conexiones.abrir();PreparedStatement p=c.prepareStatement("INSERT INTO c5_consulta(id,version_id,investigador,pregunta,respuesta,pregunta_sha,respuesta_sha) VALUES(?,?,?,?,?,?,?)")){p.setString(1,id);p.setString(2,version);p.setString(3,texto(investigador));p.setBytes(4,q);p.setBytes(5,a);p.setString(6,Integridad.hash(q));p.setString(7,Integridad.hash(a));p.executeUpdate();}return id;
 }
 public Reconstruccion reconstruir(String consulta,Motor motor)throws Exception{
  String version;byte[] q,a;try(Connection c=conexiones.abrir();PreparedStatement p=c.prepareStatement("SELECT * FROM c5_consulta WHERE id=?")){p.setString(1,consulta);try(ResultSet r=p.executeQuery()){if(!r.next())throw new NoSuchElementException(consulta);version=r.getString("version_id");q=Integridad.exigir(r.getBytes("pregunta"),r.getString("pregunta_sha"));a=Integridad.exigir(r.getBytes("respuesta"),r.getString("respuesta_sha"));}}
  byte[][] v=cargarVersion(version);byte[] nueva=motor.ejecutar(v[0],v[1],q);return new Reconstruccion(a,nueva,Arrays.equals(a,nueva));
 }
}
