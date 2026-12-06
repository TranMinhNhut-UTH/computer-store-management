"""Compile the existing demo fixture plus the CI-specific guard; never call production migration runners."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

repo = Path(__file__).resolve().parents[2]
jar = Path(sys.argv[1]).resolve()
with tempfile.TemporaryDirectory(prefix="csm-ci-bootstrap-") as work:
    work = Path(work)
    with zipfile.ZipFile(jar) as archive:
        archive.extractall(work, [p for p in archive.namelist() if p.startswith(("BOOT-INF/classes/", "BOOT-INF/lib/"))])
    classes = work / "compiled"
    classes.mkdir()
    cp = os.pathsep.join([str(classes), str(work / "BOOT-INF/classes"), str(work / "BOOT-INF/lib/*")])
    subprocess.run(["javac", "-cp", cp, "-d", str(classes), str(repo / "scripts/demo/DemoDatabase.java"),
                    str(repo / "scripts/ci/CiDatabase.java")], check=True)
    if "--check" not in sys.argv[2:]:
        subprocess.run(["java", "-cp", cp, "CiDatabase", "--bootstrap-isolated-github-ci"], check=True)
