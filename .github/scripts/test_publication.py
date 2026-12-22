"""Run real Maven file deployments and simulate missing files and conflicting publications."""
from pathlib import Path
from shutil import copytree
import sys
from tempfile import TemporaryDirectory
from unittest import TestCase
from unittest.mock import patch

from publish import artifacts, deploy


def check(root, version):
    stage = copytree("build/fish-publication", root / "stage")
    implementation, (marker,) = artifacts(version)
    repo = root / "repository"
    test = TestCase()
    deploy(stage, version, repo)

    # A stopped release can resume after the complete implementation was verified.
    (repo / marker).unlink()
    before = [(repo / name).stat().st_mtime_ns for name in implementation]
    deploy(stage, version, repo)
    test.assertEqual(before, [(repo / name).stat().st_mtime_ns for name in implementation])
    test.assertEqual((repo / marker).read_bytes(), (stage / marker).read_bytes())

    with patch("publish.subprocess.run", side_effect=AssertionError("unexpected write")):
        deploy(stage, version, repo)
        incomplete = root / "marker-only"
        copytree(repo / "fish-loom", incomplete / "fish-loom")
        with test.assertRaisesRegex(ValueError, "without its implementation"):
            deploy(stage, version, incomplete)
        (incomplete / marker).write_bytes(b"other version")
        with test.assertRaisesRegex(ValueError, "overwrite"):
            deploy(stage, version, incomplete)
        (repo / implementation[2]).unlink()
        with test.assertRaisesRegex(ValueError, "incomplete"):
            deploy(stage, version, repo)
        (stage / implementation[1]).write_bytes(b"tampered")
        with test.assertRaisesRegex(ValueError, "SHA256SUMS"):
            deploy(stage, version, repo)
        (stage / "game.jar").touch()
        with test.assertRaisesRegex(ValueError, "exactly"):
            deploy(stage, version, repo)


if __name__ == "__main__":
    with TemporaryDirectory(dir="build") as temp:
        check(Path(temp).resolve(), sys.argv[1])
    print("Fish Loom publication checks passed")
