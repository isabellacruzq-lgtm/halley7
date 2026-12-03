package halley7.concurrencia;

import halley7.custodia.Custodia;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.zip.*;

/** Conserva los insumos exactos usados por cada consulta nueva. */
public final class CustodiaIntegrada {
    private final Conexiones bd;
    private final Path raiz;
    private final String comando;
    private static final List<String> ARCHIVOS = List.of("prolog/main.pl", "prolog/hechos.pl", "prolog/reglas.pl", "datos/personal.csv", "datos/estacion.csv");
    public CustodiaIntegrada(Conexiones bd, Path raiz, String comando) {
        this.bd=bd; this.raiz=raiz; this.comando=comando;
    }
    public Custodia custodia() { return new Custodia(bd::abrir); }
    private byte[] congelar() throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(bytes)) {
            for(String nombre:ARCHIVOS) { z.putNextEntry(new ZipEntry(nombre)); z.write(Files.readAllBytes(raiz.resolve(nombre))); z.closeEntry(); }
        }
        return bytes.toByteArray();
    }
    public byte[] repetir(byte[] evidencia, byte[] motor, byte[] pregunta) throws Exception {
        Path tmp=Files.createTempDirectory("halley-c5-");
        try {
            Set<String> vistos=new HashSet<>();
            try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(motor))) {
                for(ZipEntry e; (e=z.getNextEntry())!=null;) {
                    if(!ARCHIVOS.contains(e.getName()) || !vistos.add(e.getName())) throw new IOException("Archivo de motor inesperado");
                    Path f=tmp.resolve(e.getName()); Files.createDirectories(f.getParent()); Files.copy(z,f);
                }
            }
            if(vistos.size()!=ARCHIVOS.size()) throw new IOException("Motor histórico incompleto");
            Path json=tmp.resolve("salida.json"); Files.write(json,evidencia);
            VersionEvidencia v=new VersionEvidencia(0,json,GestorEvidencia.sha256(evidencia),Instant.now());
            return new MotorProlog(comando,tmp.resolve("prolog"),tmp.resolve("datos"),Duration.ofSeconds(60),null)
                .consultar(v,new String(pregunta,StandardCharsets.UTF_8)).json().getBytes(StandardCharsets.UTF_8);
        } finally {
            try(var rutas=Files.walk(tmp)) { for(Path f:rutas.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(f); }
        }
    }
    public void completar(long id, Investigador inv, VersionEvidencia version, String pregunta) throws Exception {
        byte[] e=Files.readAllBytes(version.archivo());
        String sha=GestorEvidencia.sha256(e);
        if(!sha.equals(version.hashSha256())) throw new IOException("Evidencia alterada");
        byte[] m=congelar(), q=pregunta.getBytes(StandardCharsets.UTF_8), a=repetir(e,m,q);
        RespuestaConsulta r=RespuestaConsulta.desdeJson(new String(a,StandardCharsets.UTF_8));
        String v=UUID.randomUUID().toString(), original=UUID.randomUUID().toString(), consulta=UUID.randomUUID().toString();
        try(Connection c=bd.abrir()) {
            c.setAutoCommit(false);
            try {
                try(PreparedStatement p=c.prepareStatement("INSERT INTO c5_evidencia(id,contenido,sha,autor,motivo) VALUES(?,?,?,?,?)")) {
                    p.setString(1,original);p.setBytes(2,e);p.setString(3,sha);p.setString(4,inv.nombre());p.setString(5,"Snapshot Haskell de consulta C4 #"+id);p.executeUpdate();
                }
                try(PreparedStatement p=c.prepareStatement("INSERT INTO c5_version(id,evidencia,sha,motor,motor_sha) VALUES(?,?,?,?,?)")) {
                    p.setString(1,v);p.setBytes(2,e);p.setString(3,sha);p.setBytes(4,m);p.setString(5,GestorEvidencia.sha256(m));p.executeUpdate();
                }
                try(PreparedStatement p=c.prepareStatement("INSERT INTO c5_consulta(id,version_id,investigador,pregunta,respuesta,pregunta_sha,respuesta_sha) VALUES(?,?,?,?,?,?,?)")) {
                    p.setString(1,consulta);p.setString(2,v);p.setString(3,inv.nombre());p.setBytes(4,q);p.setBytes(5,a);p.setString(6,GestorEvidencia.sha256(q));p.setString(7,GestorEvidencia.sha256(a));p.executeUpdate();
                }
                try(PreparedStatement p=c.prepareStatement("INSERT INTO c5_enlace(id_consulta,id_custodia,id_original) VALUES(?,?,?)")) {
                    p.setLong(1,id);p.setString(2,consulta);p.setString(3,original);p.executeUpdate();
                }
                try(PreparedStatement p=c.prepareStatement("UPDATE c4_consulta SET estado='COMPLETADA', respuesta_json=?, estado_respuesta=?, fecha_fin=CURRENT_TIMESTAMP(3) WHERE id_consulta=?")) {
                    p.setString(1,r.json());p.setString(2,r.estado());p.setLong(3,id);if(p.executeUpdate()!=1)throw new SQLException("Consulta no encontrada");
                }
                c.commit();
            } catch(Exception ex) { c.rollback(); throw ex; }
        }
    }
    public String[] enlace(long id,int investigador) throws SQLException {
        try(Connection c=bd.abrir();PreparedStatement p=c.prepareStatement("SELECT e.id_custodia,e.id_original FROM c5_enlace e JOIN c4_consulta q ON q.id_consulta=e.id_consulta WHERE e.id_consulta=? AND q.id_investigador=?")) {
            p.setLong(1,id);p.setInt(2,investigador);try(ResultSet r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("Consulta sin custodia integrada o de otro investigador");return new String[]{r.getString(1),r.getString(2)};}
        }
    }
}
