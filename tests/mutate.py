"""Run a feature's JVM tests against one Kotlin source mutation at a time."""

import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "io.github.bl1eaker.aniworld"


def run_suite(project, feature):
    reports = project / "app/build/test-results/testDebugUnitTest"
    # An unsuccessful compile must never inherit the previous mutant's failures.
    for report in reports.glob("TEST-*.xml"):
        report.unlink()
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    result = subprocess.run(
        [str(wrapper), "--offline", "--quiet", ":app:testDebugUnitTest", "--rerun",
         "--tests", f"{PACKAGE}.{feature}.*"],
        cwd=project, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
    )
    cases = [case for report in reports.glob("TEST-*.xml") for case in ET.parse(report).iter("testcase")]
    tests, failures = set(), set()
    for case in cases:
        name = case.attrib["name"]
        if name in tests:
            raise SystemExit(f"Use unique test method names in {feature}: {name}")
        tests.add(name)
        if case.find("skipped") is not None or case.find("error") is not None:
            raise SystemExit(f"Skipped or broken test: {name}\n{result.stdout}")
        for failure in case.findall("failure"):
            if failure.get("type") not in ("java.lang.AssertionError", "org.junit.ComparisonFailure"):
                raise SystemExit(f"Unexpected exception in {name}: {failure.get('type')}")
            failures.add(name)
    if not cases or bool(result.returncode) != bool(failures):
        raise SystemExit(f"Test infrastructure failed.\n{result.stdout}")
    return tests, failures


def check_mutations(project, feature, spec):
    package_dir = project / "app/src/main/java" / PACKAGE.replace(".", "/")
    source = (package_dir / spec["source"]).resolve()
    if package_dir.resolve() not in source.parents or source.suffix != ".kt":
        raise SystemExit("Mutation source must be a Kotlin file in the app package.")
    original = source.read_text(encoding="utf-8")
    tests, failures = run_suite(project, feature)
    if failures:
        raise SystemExit(f"Unmodified tests failed: {sorted(failures)}")
    print(f"Baseline passed ({len(tests)} tests)", flush=True)
    killed = 0
    for mutation in spec["mutations"]:
        target = mutation["find"]
        if original.count(target) != 1 or mutation["test"] not in tests:
            raise SystemExit(f"Stale or ambiguous mutation: {mutation['name']}")
        source.write_text(original.replace(target, mutation["replace"]), encoding="utf-8")
        ran, failures = run_suite(project, feature)
        if ran != tests:
            raise SystemExit("The mutant changed which tests ran.")
        detected = mutation["test"] in failures
        killed += detected
        print("KILLED" if detected else "MISSED", mutation["name"], flush=True)
    total = len(spec["mutations"])
    print(f"{killed}/{total} mutations detected")
    return total > 0 and killed == total


def main():
    specs = {path.parents[1].name: path for path in (ROOT / "tests").glob("*/mutation/cases.json")}
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("feature", choices=sorted(specs))
    feature = parser.parse_args().feature
    spec = json.loads(specs[feature].read_text(encoding="utf-8"))
    with tempfile.TemporaryDirectory(prefix="aniharbour-mutations-") as directory:
        project = Path(directory)
        for folder in ("app/src", "tests"):
            shutil.copytree(ROOT / folder, project / folder)
        for file in ("gradle.properties", "settings.gradle.kts", "app/build.gradle.kts"):
            shutil.copyfile(ROOT / file, project / file)
        local = ROOT / "local.properties"
        if local.exists():
            sdk = [line for line in local.read_bytes().splitlines() if line.startswith(b"sdk.dir=")]
            (project / "local.properties").write_bytes(b"\n".join(sdk))
        return check_mutations(project, feature, spec)


if __name__ == "__main__":
    raise SystemExit(0 if main() else 1)
