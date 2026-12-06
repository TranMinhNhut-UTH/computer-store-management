"""Windows-only local CSM demo supervisor. Uses a private MySQL named pipe."""

import argparse
import contextlib
import getpass
import json
import msvcrt
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import zipfile


HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
DEFAULT_MYSQL = r"C:\Program Files\MySQL\MySQL Server 8.0"
STATE = Path(os.environ.get("CSM_DEMO_STATE", str(Path(os.environ["LOCALAPPDATA"]) / "CSM-Demo-V1")))
DATA = STATE / "data"
STOP = STATE / "stop.request"
READY = STATE / "ready.json"
CONFIG = STATE / "instance.json"
BOOTSTRAPPED = STATE / "initialized"


def check(condition, message):
    if not condition:
        raise RuntimeError(message)


def prepare_state():
    check(STATE.is_absolute() and Path(os.environ["LOCALAPPDATA"]).resolve() in STATE.resolve().parents,
          "Demo state must be inside LOCALAPPDATA, outside the repository.")
    for path in (STATE, DATA):
        check(not path.is_symlink() and not os.path.isjunction(path), f"Junction or link rejected: {path}")
    STATE.mkdir(exist_ok=True)


@contextlib.contextmanager
def instance_lock():
    with (STATE / "supervisor.lock").open("a+b") as lock:
        lock.seek(0)
        try:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        except OSError as error:
            raise RuntimeError("The demo supervisor is already running.") from error
        try:
            yield
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


def open_port(port):
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", port))


def mysql_identity(command, pipe):
    result = subprocess.run(command + ["--batch", "--raw", "--skip-column-names", "-e",
        "SELECT @@datadir, @@socket, @@skip_networking, VERSION()"],
        capture_output=True, text=True, timeout=5)
    if result.returncode != 0:
        return False
    fields = result.stdout.strip().split("\t")
    check(len(fields) == 4 and Path(fields[0]).resolve() == DATA.resolve()
          and fields[1:3] == [pipe, "1"] and fields[3].startswith("8.0."),
          "Refusing an unexpected MySQL instance.")
    return True


def run_logged(command, name, **options):
    with (STATE / (name + ".log")).open("wb") as log:
        return subprocess.run(command, stdout=log, stderr=subprocess.STDOUT, **options)


def start_child(command, name, **options):
    with (STATE / (name + ".log")).open("wb") as log:
        return subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT,
                                creationflags=subprocess.CREATE_NEW_PROCESS_GROUP, **options)


def terminate(child):
    if child is not None and child.poll() is None:
        child.terminate()
        child.wait(timeout=10)


def wait_for(condition, process, message):
    deadline = time.monotonic() + 50
    while time.monotonic() < deadline:
        check(process.poll() is None, message)
        check(not STOP.exists(), "Stop requested during startup.")
        if condition():
            return
        time.sleep(0.3)
    raise RuntimeError(message)


def healthy(url):
    try:
        with urllib.request.urlopen(url, timeout=2) as response:
            return response.status == 200
    except (OSError, urllib.error.URLError):
        return False


def demo_password():
    password = getpass.getpass("Choose a demo-only password (12–72 UTF-8 bytes): ") if sys.stdin.isatty() else sys.stdin.readline().rstrip("\r\n")
    check(len(password) >= 12 and len(password.encode("utf-8")) <= 72, "Use a demo password of 12–72 UTF-8 bytes.")
    return password


def start(options):
    server = backend = frontend = None
    mysql_verified = False
    java_on_path, node = shutil.which("java"), shutil.which("node")
    home = Path(options.mysql_home).resolve()
    mysqld, mysql = (home / "bin" / (name + ".exe") for name in ("mysqld", "mysql"))
    jar = REPO / "backend/target/computer-store-backend-0.0.1-SNAPSHOT.jar"
    web = REPO / "frontend"
    vite = web / "node_modules/vite/bin/vite.js"
    check(java_on_path and node and mysqld.is_file() and mysql.is_file(), "JDK 21, Node.js and MySQL 8.0 are required.")
    check(jar.is_file() and vite.is_file() and (web / "dist/index.html").is_file(), "Build the backend and frontend first.")
    check(1024 <= options.backend_port <= 65535 and 1024 <= options.frontend_port <= 65535
          and options.backend_port != options.frontend_port, "Supply two distinct nonprivileged ports.")
    child_env = {k: v for k, v in os.environ.items()
                 if not k.upper().startswith(("DB_", "SPRING_", "CSM_"))
                 and k.upper() not in {"JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"}}
    # Windows can put a forwarding java.exe on PATH. Own the JDK process directly for shutdown.
    version = subprocess.run([java_on_path, "-XshowSettings:properties", "-version"],
                             env=child_env, capture_output=True, text=True, timeout=10)
    java_home = re.search(r"^\s*java\.home\s*=\s*(.+)$", version.stderr, re.MULTILINE)
    check(version.returncode == 0 and java_home, "Cannot locate the Java runtime.")
    java = Path(java_home.group(1).strip()) / "bin/java.exe"
    check(java.is_file(), "Cannot locate the JDK launcher.")
    with instance_lock():
        for marker in (STOP, READY):
            marker.unlink(missing_ok=True)
        for port in (options.backend_port, options.frontend_port):
            open_port(port)
        initialize = not CONFIG.exists()
        if initialize:
            check(not DATA.exists(), "Unowned demo datadir; choose a fresh state before setup.")
            first_password = demo_password()
            pipe = "csm-demo-" + uuid.uuid4().hex
            CONFIG.write_text(json.dumps({"pipe": pipe}), encoding="utf-8")
            DATA.mkdir()
        else:
            check(BOOTSTRAPPED.is_file() and DATA.is_dir(),
                  "Previous initialization was incomplete. Inspect the demo logs and preserve the old state.")
            first_password = ""
            pipe = json.loads(CONFIG.read_text(encoding="utf-8"))["pipe"]
        check(re.fullmatch(r"csm-demo-[a-f0-9]{32}", pipe), "Invalid demo instance pipe.")
        server_cmd = [str(mysqld), "--no-defaults", f"--basedir={home}", f"--datadir={DATA}", "--console"]
        client = [str(mysql), "--no-defaults", "--protocol=PIPE", f"--socket={pipe}", "--user=root"]
        try:
            if initialize:
                result = run_logged(server_cmd + ["--initialize-insecure"], "mysql-initialize", timeout=90)
                check(result.returncode == 0, "MySQL initialization failed. See mysql-initialize.log.")
            server = start_child(server_cmd + ["--skip-networking", "--named-pipe",
                                 f"--socket={pipe}", "--mysqlx=OFF"], "mysql")
            wait_for(lambda: mysql_identity(client, pipe), server, "MySQL named pipe did not start. See mysql.log.")
            mysql_verified = True
            app_password = secrets.token_hex(24)
            with tempfile.TemporaryDirectory(dir=STATE, prefix="boot-") as temporary:
                unpack = Path(temporary).resolve()
                check(unpack.parent == STATE.resolve(), "Unexpected temporary artifact path.")
                with zipfile.ZipFile(jar) as archive:
                    archive.extractall(unpack, [name for name in archive.namelist()
                        if name.startswith(("BOOT-INF/classes/", "BOOT-INF/lib/"))])
                classpath = str(unpack / "BOOT-INF/classes") + ";" + str(unpack / "BOOT-INF/lib/*")
                bootstrap = run_logged([java, "-cp", classpath, str(HERE / "DemoDatabase.java"), pipe,
                    str(DATA), "init" if initialize else "resume"], "bootstrap", timeout=120, env=child_env,
                    input=(app_password + "\n" + first_password + "\n").encode("utf-8"))
            check(bootstrap.returncode == 0, "Database or grant verification failed. See bootstrap.log.")
            if initialize:
                BOOTSTRAPPED.touch()
            jdbc = "jdbc:mysql://127.0.0.1/csm_demo?socketFactory=com.mysql.cj.protocol.NamedPipeSocketFactory&path="
            jdbc += urllib.parse.quote(r"\\.\pipe" + chr(92) + pipe, safe="")
            jdbc += "&sslMode=DISABLED&allowPublicKeyRetrieval=true&connectTimeout=1000"
            backend_env = child_env | {"SPRING_DATASOURCE_URL": jdbc,
                "SPRING_DATASOURCE_USERNAME": "csm_demo_app", "SPRING_DATASOURCE_PASSWORD": app_password}
            backend = start_child([java, "-jar", str(jar), "--spring.flyway.enabled=false",
                "--spring.jpa.hibernate.ddl-auto=validate", "--server.address=127.0.0.1",
                f"--server.port={options.backend_port}", "--csm.inventory-workflows.enabled=true",
                "--csm.revenue-reports.enabled=true", "--csm.payment.enabled=true", "--csm.staff-management.enabled=true",
                "--spring.config.location=classpath:/application.properties",
                "--debug=false", "--logging.level.root=WARN"], "backend", cwd=STATE, env=backend_env)
            api = f"http://127.0.0.1:{options.backend_port}"
            wait_for(lambda: healthy(api + "/api/health"), backend, "Backend health failed. See backend.log.")
            vite_config = STATE / "preview.mjs"
            vite_config.write_text("export default " + json.dumps(
                {"preview": {"proxy": {"/api": {"target": api}}}}), encoding="ascii")
            frontend = start_child([node, str(vite), "preview", "--host", "127.0.0.1",
                "--port", str(options.frontend_port), "--strictPort", "--config", str(vite_config)],
                "frontend", cwd=web, env=child_env)
            ui = f"http://127.0.0.1:{options.frontend_port}"
            wait_for(lambda: healthy(ui + "/api/health"), frontend, "Frontend proxy health failed. See frontend.log.")
            READY.write_text(json.dumps({"frontend": ui, "health": api + "/api/health"}), encoding="utf-8")
            print(f"Demo running at {ui}; backend health {api}/api/health", flush=True)
            print("Accounts: warehouse.demo, manager.demo, sales.demo, admin.demo", flush=True)
            while not STOP.exists():
                check(all(child.poll() is None for child in (server, backend, frontend)), "A demo process exited. See its log.")
                time.sleep(0.4)
        finally:
            READY.unlink(missing_ok=True)
            try:
                terminate(frontend)
            finally:
                try:
                    terminate(backend)
                finally:
                    if server is not None and server.poll() is None:
                        try:
                            if mysql_verified and mysql_identity(client, pipe):
                                run_logged(client + ["-e", "SHUTDOWN"], "mysql-shutdown", timeout=10)
                                server.wait(timeout=12)
                        finally:
                            terminate(server)
                    STOP.unlink(missing_ok=True)


def stop():
    try:
        with instance_lock():
            print("Demo is not running.")
            return
    except RuntimeError as error:
        if str(error) != "The demo supervisor is already running.":
            raise
    STOP.touch()
    for _ in range(100):
        if not STOP.exists():
            print("Demo stopped. Data retained.")
            return
        time.sleep(0.3)
    raise RuntimeError("Demo did not stop within 30 seconds. Check the supervisor and logs.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["start", "stop", "status"])
    parser.add_argument("--mysql-home", default=os.environ.get("CSM_MYSQL_HOME", DEFAULT_MYSQL))
    parser.add_argument("--backend-port", type=int, default=os.environ.get("CSM_DEMO_BACKEND_PORT", "18082"))
    parser.add_argument("--frontend-port", type=int, default=os.environ.get("CSM_DEMO_FRONTEND_PORT", "15174"))
    args = parser.parse_args()
    prepare_state()
    if args.command == "start":
        start(args)
    elif args.command == "stop":
        stop()
    elif READY.is_file():
        urls = json.loads(READY.read_text(encoding="utf-8"))
        check(healthy(urls["health"]), "Demo health check failed.")
        print(f"Demo healthy at {urls['frontend']}")
    else:
        print("Demo is not ready.")


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(0)
    except (OSError, RuntimeError, ValueError, subprocess.TimeoutExpired) as error:
        sys.exit(f"Demo: {error}")
