"""Deploy the exact staged Fish Loom implementation, then its plugin marker."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import urllib.error
import urllib.request

RELEASES = "https://maven.limingzxc.top/repository/maven-releases/"


def artifacts(version):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise ValueError("Expected a stable Fish Loom version")
    base = f"org/moddedmite/fish-loom/{version}/fish-loom-{version}"
    marker = f"fish-loom/fish-loom.gradle.plugin/{version}/fish-loom.gradle.plugin-{version}.pom"
    return (base + ".pom", base + ".jar", base + ".module", base + "-sources.jar"), (marker,)


def verify(stage, files):
    actual = {p.relative_to(stage).as_posix() for p in stage.rglob("*") if not p.is_dir()}
    if actual != set(files) | {"SHA256SUMS"} or any(p.is_symlink() for p in stage.rglob("*")):
        raise ValueError("Expected exactly the staged implementation, marker and SHA256SUMS")
    data = {name: (stage / name).read_bytes() for name in sorted(files)}
    sums = "".join(f"{hashlib.sha256(content).hexdigest()}  {name}\n" for name, content in data.items())
    if (stage / "SHA256SUMS").read_text(encoding="utf-8") != sums:
        raise ValueError("Fish Loom publication does not match SHA256SUMS")
    return data


def read(repo, name):
    if isinstance(repo, Path):
        try:
            return (repo / name).read_bytes()
        except FileNotFoundError:
            return None
    try:
        with urllib.request.urlopen(repo + name, timeout=30) as response:
            if response.status != 200:
                raise RuntimeError(f"Unexpected HTTP {response.status} for {name}")
            return response.read()
    except urllib.error.HTTPError as error:
        if error.code != 404:
            raise
        return None


def present(repo, files, data):
    existing = [read(repo, name) for name in files]
    if all(item is None for item in existing):
        return False
    if existing != [data[name] for name in files]:
        raise ValueError(f"Refusing to overwrite changed or incomplete files for {files[0]}")
    return True


def deploy(stage, version, repo):
    implementation, marker = artifacts(version)
    data = verify(stage, implementation + marker)
    # Inspect both coordinates before the first write. Never advertise an incomplete plugin.
    ready = present(repo, implementation, data)
    advertised = present(repo, marker, data)
    if advertised and not ready:
        raise ValueError("Found a plugin marker without its implementation")
    url = repo.as_uri() if isinstance(repo, Path) else repo
    command = ["mvn", "-B", "-ntp", "org.apache.maven.plugins:maven-deploy-plugin:3.1.4:deploy-file",
               "-DrepositoryId=moddedmite", f"-Durl={url}"]
    if not ready:
        pom, jar, module, sources = (stage / name for name in implementation)
        # The empty first classifier preserves Gradle's unclassified .module file.
        subprocess.run(command + [f"-Dfile={jar}", f"-DpomFile={pom}", f"-Dfiles={module},{sources}",
                                  "-Dclassifiers=,sources", "-Dtypes=module,jar"], check=True)
        if not present(repo, implementation, data):
            raise RuntimeError("Cannot read back the Fish Loom implementation")
    if not advertised:
        pom = stage / marker[0]
        subprocess.run(command + ["-Dpackaging=pom", f"-Dfile={pom}", f"-DpomFile={pom}"], check=True)
        if not present(repo, marker, data):
            raise RuntimeError("Cannot read back the Fish Loom plugin marker")
    print(f"Verified Fish Loom {version}: {int(not ready) + int(not advertised)} modules published")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version")
    parser.add_argument("--stage", type=Path, default=Path("build/fish-publication"))
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--local-repository", type=Path)
    mode.add_argument("--publish", action="store_true")
    args = parser.parse_args()
    if args.publish:
        if (os.environ.get("GITHUB_EVENT_NAME") != "workflow_dispatch"
                or os.environ.get("GITHUB_REF") != "refs/tags/v" + args.version):
            parser.error("Run the manual release workflow on the matching Fish Loom tag")
        if not all(os.environ.get(key) for key in ("MAVEN_USERNAME", "MAVEN_PASSWORD")):
            parser.error("Missing ModdedMITE release credentials")
    deploy(args.stage.resolve(), args.version, RELEASES if args.publish else args.local_repository.resolve())
