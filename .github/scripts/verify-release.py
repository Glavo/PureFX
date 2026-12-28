"""Check release coordinates, signatures and contents before uploading."""
import hashlib
import io
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile

version = sys.argv[1]
out = Path("build/distributions")
modules = {"javafx-base", "javafx-graphics", "javafx-controls", "javafx-fxml",
           "javafx-swing", "javafx-swt", "javafx-web", "javafx-media", "jdk-jsobject", "jfx-incubator-input", "jfx-incubator-richtext"}
with (ZipFile(out / f"purefx-central-{version}.zip") as repo,
      ZipFile(out / f"purefx-sdk-{version}.zip") as sdk,
      ZipFile(out / f"purefx-jmods-{version}.zip") as jmods):
    assert "legal/LICENSE" in sdk.namelist()
    assert {p for p in sdk.namelist() if p.endswith(".jar")} == {
        f"lib/{artifact}-{version}.jar" for artifact in modules}
    assert set(jmods.namelist()) == {artifact.replace("-", ".") + ".jmod" for artifact in modules}
    expected = set()
    for artifact in sorted(modules | {"purefx-bom"}):
        stem = f"org/glavo/purefx/{artifact}/{version}/{artifact}-{version}"
        pom = ET.fromstring(repo.read(stem + ".pom"))
        for name, value in [("groupId", "org.glavo.purefx"), ("artifactId", artifact), ("version", version)]:
            assert pom.findtext("{*}" + name) == value, stem
        for name in ["name", "description", "url", "licenses", "developers", "scm"]:
            assert pom.find("{*}" + name) is not None, stem
        assert not pom.findall(".//{*}classifier"), stem
        expected.update([stem + ".module", stem + ".pom"])
        if artifact == "purefx-bom":
            assert {d.text for d in pom.findall(".//{*}dependency/{*}artifactId")} == modules
            continue
        expected.update(stem + suffix for suffix in (".jar", "-sources.jar", "-javadoc.jar"))
        binary = repo.read(stem + ".jar")
        assert binary == sdk.read(f"lib/{artifact}-{version}.jar")
        module = artifact.replace("-", ".")
        with (ZipFile(io.BytesIO(binary)) as jar,
              ZipFile(io.BytesIO(jmods.read(module + ".jmod"))) as jmod):
            assert "module-info.class" in jar.namelist()
            assert f"META-INF/native-image/org.glavo.purefx/{artifact}/reachability-metadata.json" in jar.namelist()
            for path in jar.namelist():
                assert not path.endswith((".dll", ".so", ".dylib", ".jnilib")), path
                if path.endswith(".class") and path != "module-info.class":
                    assert jar.read(path) == jmod.read("classes/" + path), path
    assert {p for p in repo.namelist() if p.endswith((".pom", ".jar", ".module"))} == expected
    for path in expected:
        data = repo.read(path)
        assert data and repo.read(path + ".asc").startswith(b"-----BEGIN PGP SIGNATURE-----"), path
        for algorithm in ("md5", "sha1", "sha256", "sha512"):
            checksum = repo.read(path + "." + algorithm).decode().strip()
            assert checksum == hashlib.new(algorithm, data).hexdigest(), path
    print(f"Checked {len(expected)} signed artifacts, {len(modules)} SDK JARs and their JMODs")
