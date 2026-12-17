# Docker and deployment

## 1. What a deployment has to recreate

On the Mac, the server runs on things that happen to be there:

```
java -jar build/libs/liftcode-server-0.0.1-SNAPSHOT.jar
  ├─ Java 21      installed on the Mac
  ├─ the jar      built by ./gradlew bootJar (about 57 MB)
  ├─ .env         in the project folder: the database password and the token signing key
  ├─ PostgreSQL   the postgres-development container, localhost:5432
  └─ port 8080    reachable from this Mac and its simulator only
```

A server elsewhere has none of these. A deployment recreates them there, and makes the server reachable from the app over HTTPS.

The Java version alone is enough to break it. The default `java` on this Mac is 17:

```
$ java -jar build/libs/liftcode-server-0.0.1-SNAPSHOT.jar
java.lang.UnsupportedClassVersionError: com/liftcode/liftcode_server/LiftcodeServerApplication has been compiled
by a more recent version of the Java Runtime (class file version 65.0), this version of the Java Runtime only
recognizes class file versions up to 61.0
```

Docker packs Java 21, the jar and the command that starts it into one image, so every machine that runs the image runs the same files. It does not bring the secrets, the database or an HTTPS address. Those are set up apart from the image.

## 2. Image and container

An image is not a copy of the Mac. It holds the files of a small Linux system, Java, the jar, and the command that starts it:

```
image (files, read-only)
  ├─ files of a small Linux distribution (libc, a shell, ...)
  ├─ Java 21
  ├─ app.jar
  └─ start command: java -jar app.jar

container = a running process started from the image
```

- An image is to a container what a class is to an instance. One image can run as many containers.
- A container is not a virtual machine. It shares the Linux kernel of the machine it runs on, so it starts in seconds. macOS is not Linux, so Docker Desktop runs a small Linux VM and starts containers inside it.
- A container writes to a layer of its own on top of the read-only image. Removing the container removes that layer.

So data that must outlive a container goes to a mount, a folder outside the container:

```
postgres-development
  /Users/taewoongheo/liftcode-pgdata  ->  /var/lib/postgresql   (bind mount)
  data directory: /var/lib/postgresql/19/docker
```

A new container on the same folder finds the data. A new major version does not. Since PostgreSQL 18 the image keeps its data under a folder named for the version, so a `postgres:20` container would look in `20/docker`, find nothing, and start an empty database. The data is still on disk, but moving it to the new version takes `pg_upgrade`. This container runs `postgres:latest`, which turns into the next major version after a pull. A production database names its major version, as in `postgres:19`.

The server's image does not contain PostgreSQL. PostgreSQL runs from its own image in a container of its own, or as a hosted service, and the server connects to it over the network. The server's container keeps nothing, because its data is in PostgreSQL. It can be removed and replaced by a container of a newer image at any time, and that is what a deployment does.

## 3. Dockerfile and layers

A Dockerfile is the recipe for an image. Each instruction adds a layer:

```dockerfile
FROM <base image>:<tag>        # the image to build on, such as one that already has Java
WORKDIR /app                   # the folder the following instructions work in
COPY <path in the build context> <path in the image>
RUN <command>                  # runs once, while the image is built
ENTRYPOINT ["java", "-jar", "app.jar"]   # runs each time a container starts
```

`docker build .` sends the folder `.`, the build context, to the builder. `COPY` takes files from it only.

Docker reuses a layer when its instruction and its input files have not changed. Once one layer changes, every layer after it is built again, so what changes least goes first. The jar is 57 MB, but almost all of it is libraries (`java -Djarmode=tools -jar app.jar extract --layers`):

```
dependencies           54 MB    changes when a library is added or upgraded
spring-boot-loader     0.6 MB
snapshot-dependencies  0 MB
application            1.9 MB   changes with every commit
```

Copied as one file, the jar makes a new 57 MB layer for a one-line change, and that layer is uploaded again. Copied as these four folders, only the 1.9 MB layer changes.

### A deleted file stays in its layer

```
layer 2  COPY . .       .env is stored in this layer
layer 3  RUN rm .env    only a mark that .env is gone is stored here
```

A container sees the layers merged, so it finds no `.env`. The image still holds layer 2, and anyone who has the image can unpack it (`docker save`) and read the file. Images are pushed to registries and pulled onto servers, so "anyone who has the image" is more people than it seems. A secret must never enter a layer. `.dockerignore` keeps files out of the build context, so that no `COPY` can take them:

```
.env
.git/
.gradle/
```

Whether `build/` belongs there depends on where the jar is built. An image that copies the jar from `build/libs` needs it.

## 4. Settings, secrets and the network

### Settings come from environment variables

The image holds no secrets, so they are given to the container when it starts. Spring Boot reads environment variables as settings: dots become underscores, dashes are dropped, and letters are upper case.

```
spring.datasource.url               ->  SPRING_DATASOURCE_URL
liftcode.auth.access-token.secret   ->  LIFTCODE_AUTH_ACCESSTOKEN_SECRET
```

```bash
docker run -e SPRING_DATASOURCE_URL=jdbc:postgresql://... -e DB_PASSWORD -e LIFTCODE_AUTH_ACCESSTOKEN_SECRET liftcode-server
```

`-e NAME` without a value passes the variable of that name from the shell, so the secret does not end up in the command history. `.env` is not in the container, and `spring.config.import` marks it `optional`, so the server starts without it. Started this way with only environment variables, the server was up in 2.4 seconds.

### `localhost` is the container itself

Each container has a network of its own, and `localhost` in it means that container. The Mac's PostgreSQL listens on the Mac's port 5432, not on the container's:

```
$ docker run --rm --entrypoint pg_isready postgres:latest -h localhost -p 5432
localhost:5432 - no response
$ docker run --rm --entrypoint pg_isready postgres:latest -h host.docker.internal -p 5432
host.docker.internal:5432 - accepting connections
```

So the server in a container cannot use `jdbc:postgresql://localhost:5432/liftcode`, even on the same machine as the database.

| Where the database is | Address from the server's container |
|---|---|
| A port the Mac publishes (`postgres-development` publishes 5432) | `host.docker.internal:5432`, which Docker Desktop resolves to the Mac |
| Another container on the same Docker network | the container's name, as in `postgres:5432` |
| A hosted database such as Neon | its host name |

Publishing works the other way too. `-p 8080:8080` forwards the machine's port 8080 to the container's, and without it nothing outside the container reaches the server.

## 5. CPU type and memory

### CPU type

The jar is bytecode, which the JVM runs on any CPU. The rest of the image is machine code for one CPU type:

```
image
  ├─ Linux files (libc, ...)   machine code, one build per CPU type
  ├─ the java executable       machine code, one build per CPU type
  └─ app.jar                   bytecode, any CPU
```

| Machine | CPU |
|---|---|
| This Mac (Apple silicon) | arm64 |
| Oracle's free server (Ampere A1) | arm64 |
| Cloud Run | amd64 (x86-64) |

An image built on this Mac is arm64, and runs on Oracle's A1 as it is. Cloud Run would refuse it with `exec format error`, and needs `docker buildx build --platform linux/amd64`. The Java base image (`eclipse-temurin`) is published for both. On this Mac, the `RUN` steps of an amd64 build run under emulation and are slow; `COPY` steps only move files.

### Memory

The JVM sets its largest heap to a quarter of the memory it sees: the container's limit when there is one, or else the machine's. The rest of the process (classes, threads, compiled code) needs room on top of the heap.

| Measured on the Mac | Memory |
|---|---|
| The server, largest heap 256 to 384 MB, 300 requests | about 370 to 385 MB |
| PostgreSQL | about 223 MB |

Oracle's A1 has 12 GB, so both fit with room to spare. A small limit is what needs care: in a 512 MB container the largest heap would be 128 MB, and `-XX:MaxRAMPercentage` raises the share.

## 6. Where it runs, and HTTPS

### Getting the image there

A registry (Docker Hub, GitHub Container Registry, Google's Artifact Registry) stores images. The Mac pushes an image with a tag, and the server pulls it. Tag each image with its commit, not only `latest`, so that the previous image can be started again. Starting an older server is not always safe, though: after old change log entries are cleared, an older server must not run on that database (`docs/sync-change-log-retention.md`).

### The two candidates

| | Oracle A1 | Cloud Run + Neon |
|---|---|---|
| What it is | A Linux machine to manage | A service that runs the image when requests come |
| CPU | arm64 | amd64 |
| Database | A `postgres:19` container on the same machine, with a mount and backups to set up | Neon, which needs `sslmode=require` |
| Always running | Yes | No. It stops after idle time, and the next request waits for the JVM to start (2.4 s on the Mac) and for Neon to wake |
| The one-minute job | Runs | Gets CPU only while a request is handled, so an outside scheduler (Cloud Scheduler) has to call it |
| HTTPS | To set up | Given, on a `run.app` address |
| Opening the port | In two places: the network's security list and the machine's own firewall | Nothing to open |
| Risk | Oracle may reclaim an idle free machine: CPU, network and memory all under 20% for 7 days. This server uses about 0.6 of 12 GB | Free limits per month |

### Oracle's idle reclamation

Oracle calls a free machine idle when, over 7 days, CPU (95th percentile), network and memory are all under 20%, and may then reclaim it. Notices quoted on Oracle's forums say it is stopped, and can be started again while the region has A1 capacity. A small server is idle by these numbers whatever its users do: this one uses about 5% of the memory.

All three have to be true, so memory over 20% (2.4 GB of 12 GB) is enough. A memory limit (`docker run --memory`) does not raise use: it is a ceiling. The JVM reserves its heap, but the operating system hands out a page only when it is first written. `-XX:+AlwaysPreTouch` writes every page of the heap at start. Measured in a Linux container on the Mac:

| `JAVA_TOOL_OPTIONS` | Memory used | Start |
|---|---|---|
| `-Xms1g -Xmx1g` | 627 MB | 2.8 s |
| `-Xms1g -Xmx1g -XX:+AlwaysPreTouch` | 1.34 GB | 2.6 s |

So a 3 GB heap touched at start takes the server to about 3.3 GB, over the 2.4 GB:

```bash
docker run -e JAVA_TOOL_OPTIONS="-Xms3g -Xmx3g -XX:+AlwaysPreTouch" ... liftcode-server
```

The same run on macOS itself showed far less, because macOS compresses pages that hold only zeros. Measure on Linux.

This relies on the rule as it is now. Upgrading the account to Pay As You Go is said to end reclamation, with the free resources still free, but use beyond the free limits is then charged.

### HTTPS

The app cannot use plain HTTP. iOS blocks it by default (App Transport Security), and the requests carry tokens that anyone on the path could read. HTTPS needs a certificate for a host name, so a bare IP address is not enough. On Oracle, a reverse proxy such as Caddy sits in front of the server, gets a free Let's Encrypt certificate for the host name, renews it, and forwards requests to port 8080:

```
app ──HTTPS:443──> Caddy ──HTTP:8080──> server container ──5432──> postgres container
```

## 7. The first image

1. Write `.dockerignore` before the Dockerfile, with `.env` in it.
2. Write a Dockerfile that runs the jar. Choose where the jar is built (section 3) and which Java image to start from.
3. Build and run it against the Mac's database:

```bash
./gradlew bootJar
docker build -t liftcode-server .
export DB_PASSWORD="$(grep '^DB_PASSWORD=' .env | cut -d= -f2-)"
export LIFTCODE_AUTH_ACCESSTOKEN_SECRET="$(grep '^liftcode.auth.access-token.secret=' .env | cut -d= -f2-)"
docker run --rm -p 8080:8080 \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://host.docker.internal:5432/liftcode \
  -e DB_PASSWORD -e LIFTCODE_AUTH_ACCESSTOKEN_SECRET \
  liftcode-server
```

4. Check it from another terminal. A 401 means the server is up and asked for a token:

```bash
curl -i -X POST http://localhost:8080/sync/pull
```

5. Check that no secret went in. The first prints nothing; the second lists the layers and their sizes:

```bash
docker run --rm --entrypoint sh liftcode-server -c 'find / -name .env 2>/dev/null'
docker history liftcode-server
```

| Symptom | Where to look |
|---|---|
| `Connection refused` to the database | Section 4: what `localhost` means in a container |
| `exec format error` | Section 5: the image's CPU type and the machine's |
| A new 57 MB layer for every change | Section 3: the jar's layers |

## 8. The Oracle server

### The machine

Free A1 machines exist only in the home region, and the home region cannot be changed. This account's is South Korea North (Chuncheon), not the US. Sync runs in the background, so the extra 0.15 to 0.2 seconds per round trip from the US shows only where a user waits: sign-in, the first sync, and account deletion. The app calls a host name, not an IP address, so moving the server later needs a restore and a new DNS record, not an app update.

The free limit is 1,500 OCPU hours and 9,000 GB hours a month: 2 OCPUs and 12 GB running all month, for the whole account. Old machines count against it, and on a Pay As You Go account a new machine past the limit is created and charged instead of refused.

| Setting | Choice | Why |
|---|---|---|
| Shape | `VM.Standard.A1.Flex`, 2 OCPUs, 12 GB | The defaults are 1 and 6; set them. On Ampere, one OCPU is one core. |
| Image | Canonical Ubuntu 26.04, not Minimal | Supported until 2031, and Docker supports it. Minimal lacks common tools. The ARM build is chosen from the shape, so its name does not say `aarch64`. |
| SSH key | Made on the Mac with `ssh-keygen -t ed25519`, with a passphrase | The private key never passes through a browser download. The passphrase encrypts the key file. |
| Network | The existing VCN and public subnet, with a public IPv4 address | A new VCN would leave the old one behind. |
| Boot volume | 46.6 GB, the default | Data and images take a few GB. It can grow while the machine runs. |

Check what was created:

```bash
uname -m && nproc && free -h    # aarch64, 2, about 11Gi
```

### Docker on the server

Docker's own apt repository is added first: its signing key lets apt verify that a package came from Docker, the same idea as an SSH key. Installing `docker-ce` registers the daemon with systemd and starts it, and it starts again at every boot. There is no app to open as on the Mac. The `docker` command is a client that sends requests to that daemon.

### Moving the image

Without a registry, the Mac streams the image over SSH. The command runs on the Mac, because the server cannot reach the Mac:

```bash
docker save liftcode-server | gzip | ssh -i ~/.ssh/oracle-liftcode ubuntu@<server IP> 'gunzip | sudo docker load'
```

The whole image goes every time. A registry sends only the layers that changed, which matters once deploys are automated.

A pipe runs every command even when an earlier one fails. With Docker Desktop off, `docker save` failed and the server answered `unrecognized image format`: the cause was the first error line, not the last.

### Compose

```
~/liftcode/
├─ compose.yaml   what to run (no secrets)
├─ .env           the secrets, only on this server
├─ Caddyfile
├─ pgdata/        the database
└─ caddy_data/    the certificates
```

The secrets are made on the server and never printed. The Mac's `.env` is not copied: production secrets differ from development ones.

```bash
umask 077
printf 'DB_PASSWORD=%s\nACCESS_TOKEN_SECRET=%s\n' "$(openssl rand -hex 24)" "$(openssl rand -hex 32)" > .env
```

Compose fills `${...}` in `compose.yaml` from `.env` in the same folder. A heredoc that writes the file has to be quoted (`<<'EOF'`), or the shell fills them in first.

| Line | Why |
|---|---|
| `postgres:19` | A pinned major version. `latest` moves to 20 one day, which cannot read 19's files. |
| `./pgdata:/var/lib/postgresql` | The data outlives the container. |
| `healthcheck` and `depends_on: condition: service_healthy` | The server starts after the database accepts connections. |
| `jdbc:postgresql://postgres:5432/liftcode` | The database by its service name. |
| Only the needed variables per service | The database never sees the token secret. |
| `127.0.0.1:8080:8080` | Port 8080 answers only on the server itself. |
| `restart: unless-stopped` | Containers come back after a crash or a reboot. |

Containers are named `<folder>-<service>-<number>`, such as `liftcode-server-1`. Other containers reach them by the service name.

### The way in from outside

```
app ──DNS──> api.<domain> = server IP
    ──> Oracle security list (22, 80, 443)
    ──> Caddy :80/:443 ──> server :8080 ──> postgres :5432
```

| Layer | What it does |
|---|---|
| DNS | An A record `api` with the server's IP. In Cloudflare, "DNS only": with the proxy on, Cloudflare ends HTTPS itself, and its SSL mode has to match Caddy's. |
| Security list | Oracle's firewall in front of the subnet. It allows 22, 80, and 443. |
| The server's firewall | Ports that Docker publishes skip the INPUT rules and go straight to the container. That is why 8080 is bound to `127.0.0.1`: `8080:8080` would put it on the internet with only the security list in front. |
| Caddy | Gets a Let's Encrypt certificate for the name in the Caddyfile, renews it, and forwards to `server:8080`. Let's Encrypt checks the name over port 80, so DNS and port 80 have to work before Caddy starts. |

```
api.<domain> {
	reverse_proxy server:8080
}
```

`./caddy_data:/data` keeps the certificates. Without it every restart asks for a new one, and Let's Encrypt limits how often the same name is issued.

Checks, from the Mac. A 401 over HTTPS means the whole path works:

```bash
dig +short api.<domain>
curl -i -X POST https://api.<domain>/sync/pull
```

### Adding secrets later

A secret goes into the server's `.env` without showing on a screen or in a shell history. A file goes through SSH's standard input, and a typed value through `read -s`:

```bash
# On the Mac: the Apple key, without its header lines, appended to the server's .env
grep -v -- '-----' AuthKey_<key ID>.p8 | tr -d '\n' | ssh ... 'umask 077; { printf "APPLE_PRIVATE_KEY="; cat; printf "\n"; } >> ~/liftcode/.env'

# On the server: a key pasted from a dashboard
read -rs -p 'RevenueCat secret key: ' RC; echo; printf 'REVENUECAT_SECRET_KEY=%s\n' "$RC" >> .env; unset RC

# Check the names, not the values
sed 's/=.*/=<hidden>/' .env
```

Each value also needs a line in `compose.yaml` that passes it to the server under its Spring name, such as `LIFTCODE_ACCOUNTDELETION_APPLE_KEYID: ${APPLE_KEY_ID}`. `docker compose up -d` then recreates only the containers whose settings changed.

A secret that was pasted into a chat or a ticket counts as leaked: revoke it and issue a new one. Pass files by path, never by attaching them.

### Deploying a new version

```bash
# On the Mac
./gradlew bootJar && docker build -t liftcode-server .
docker save liftcode-server | gzip | ssh ... 'gunzip | sudo docker load'
# On the server, in ~/liftcode
sudo docker compose up -d
```

Compose sees that the `liftcode-server` image changed and recreates the server container. Requests fail for the few seconds the new one takes to start.
