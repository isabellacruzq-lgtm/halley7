# Calculadora web + Docker + Docker Hub + AWS EC2

Calculadora en HTML, CSS y JS puro (sin frameworks ni dependencias), con estilo skeuomórfico. Se sirve con el `httpd` de BusyBox y la imagen final pesa unos 5 MB.

```
calculadora/
├── index.html          # estructura
├── style.css           # estilo skeuomórfico
├── app.js              # lógica de la calculadora
├── Dockerfile          # busybox + los 3 archivos
└── docker-compose.yml  # para usar en AWS, descargando la imagen de Docker Hub
```

Se usa con el mouse o con el teclado: números, `+ - * /`, `Enter` (=), `Esc` (borrar).

---

## 1. Construir y probar en local

```bash
cd calculadora

# (opcional) sin Docker: abre index.html directamente en el navegador

# construir la imagen
docker build -t calculadora:local .

# ejecutar el contenedor
docker run --rm -p 8080:8080 calculadora:local

# abre en el navegador
http://localhost:8080
```

---

## 2. Subir la imagen a Docker Hub

1. Crea una cuenta gratis en <https://hub.docker.com> (tu **usuario** es lo que va en `TU_USUARIO`).
2. Inicia sesión desde la terminal:

   ```bash
   docker login
   ```

3. Construye y sube la imagen.

   **Importante:** un Mac con Apple Silicon (M1/M2/M3...) genera imágenes `arm64`, pero las instancias gratuitas `t2.micro`/`t3.micro` de AWS son `amd64` (x86_64). Si subes solo `arm64`, en AWS verás el error `exec format error`. Por eso se construye para las dos arquitecturas a la vez:

   ```bash
   docker buildx build \
     --platform linux/amd64,linux/arm64 \
     -t TU_USUARIO/calculadora:1.0 \
     -t TU_USUARIO/calculadora:latest \
     --push .
   ```

   Si aparece `Multi-platform build is not supported for the docker driver`, crea un builder compatible y repite el comando:

   ```bash
   docker buildx create --name multi --use
   ```

4. Verifica en <https://hub.docker.com/r/TU_USUARIO/calculadora>, en la pestaña **Tags**: deben aparecer `linux/amd64` y `linux/arm64`.

> Alternativa sin buildx (solo una arquitectura): `docker build -t TU_USUARIO/calculadora:1.0 .` y luego `docker push TU_USUARIO/calculadora:1.0`. En un Mac M1+ añade `--platform linux/amd64` al build.

---

## 3. Crear la instancia gratuita en AWS (EC2)

1. Entra a la consola de AWS → **EC2** → **Launch instance**.
2. Configura:
   - **Name:** `calculadora`
   - **AMI:** *Ubuntu Server 24.04 LTS* (marcada como *Free tier eligible*)
   - **Instance type:** `t2.micro` o `t3.micro` (la que diga *Free tier eligible* en tu región)
   - **Key pair:** *Create new key pair* → tipo RSA, formato `.pem` → se descarga `calculadora.pem`. Guárdalo, no se puede volver a descargar.
   - **Network settings** → *Edit* / marca:
     - ✅ *Allow SSH traffic from* → **My IP**
     - ✅ *Allow HTTP traffic from the internet* (puerto 80)
   - **Storage:** deja los 8 GB por defecto (el free tier cubre hasta 30 GB).
3. **Launch instance**. Cuando el estado sea *Running*, copia la **Public IPv4 address**.

---

## 4. Conectarse e instalar Docker en la instancia

Desde tu computador:

```bash
chmod 400 ~/Downloads/calculadora.pem
ssh -i ~/Downloads/calculadora.pem ubuntu@IP_PUBLICA
```

(También puedes usar el botón **Connect → EC2 Instance Connect** de la consola, desde el navegador.)

Ya dentro de la instancia:

```bash
sudo apt update
sudo apt install -y docker.io docker-compose-v2
sudo systemctl enable --now docker
sudo usermod -aG docker ubuntu   # para usar docker sin sudo
exit                             # sal y vuelve a entrar para que aplique el grupo
```

Vuelve a conectarte y verifica:

```bash
docker --version
docker compose version
```

---

## 5. Levantar la calculadora con Docker Compose desde Docker Hub

En la instancia, crea una carpeta y el `docker-compose.yml` (cambia `TU_USUARIO`):

```bash
mkdir ~/calculadora && cd ~/calculadora

cat > docker-compose.yml <<'EOF'
services:
  calculadora:
    image: TU_USUARIO/calculadora:1.0
    container_name: calculadora
    ports:
      - "80:8080"
    restart: unless-stopped
EOF
```

No hace falta copiar el código fuente: Compose descarga la imagen ya construida de Docker Hub.

```bash
docker compose up -d      # descarga la imagen y arranca el contenedor
docker compose ps         # ver estado
docker compose logs -f    # ver logs (Ctrl+C para salir)
```

Prueba desde la misma instancia:

```bash
curl http://localhost
```

Y desde tu navegador:

```
http://IP_PUBLICA
```

`restart: unless-stopped` hace que el contenedor vuelva a arrancar solo si la instancia se reinicia.

> Si la imagen es **privada** en Docker Hub, ejecuta `docker login` en la instancia antes de `docker compose up`.

---

## 6. Publicar una nueva versión

En tu computador, tras cambiar el código:

```bash
docker buildx build --platform linux/amd64,linux/arm64 \
  -t TU_USUARIO/calculadora:1.1 -t TU_USUARIO/calculadora:latest --push .
```

En la instancia, cambia `1.0` por `1.1` en `docker-compose.yml` y:

```bash
docker compose pull
docker compose up -d
```

---

## 7. Apagar todo (para no generar cobros)

```bash
docker compose down   # en la instancia
```

En la consola de EC2: **Instance state → Stop** (pausa) o **Terminate** (borra la instancia). El free tier tiene un límite de horas y la IP pública también consume crédito, así que termina la instancia cuando acabes el laboratorio y revisa **Billing** en la consola.

---

## Problemas comunes

| Síntoma | Causa / solución |
|---|---|
| `exec format error` en AWS | Subiste solo la imagen `arm64`. Usa `buildx` con `--platform linux/amd64,linux/arm64`. |
| El navegador no carga `http://IP` | El Security Group no tiene el puerto 80 abierto, o usaste `https://` en vez de `http://`. |
| `permission denied ... docker.sock` | No cerraste sesión después de `usermod -aG docker ubuntu`. |
| `pull access denied` | `TU_USUARIO` mal escrito o imagen privada sin `docker login`. |
| `Permission denied (publickey)` al hacer SSH | Usuario incorrecto (en Ubuntu es `ubuntu`) o falta `chmod 400` al `.pem`. |
