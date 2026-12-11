package com.scivicslab.k8spups.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The scripts of the image of the Slurm cluster (docker/slurm-cluster/scripts), run with bash on a temporary directory in
 * place of the user's storage: the months the user chose go into slurmdbd.conf and stay the default of the next launch,
 * and each container's passwd is put in place whole.
 */
class SlurmClusterScriptsTest {

    private static final Path SCRIPTS = Path.of("docker/slurm-cluster/scripts").toAbsolutePath();

    private static String run(Path slurmDir, Map<String, String> env, String... command) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
        pb.environment().put("SLURM_DIR", slurmDir.toString());
        pb.environment().put("POD_IP", "10.0.0.5");
        pb.environment().put("POD_NAME", "pups-slurm-cluster-s1");
        pb.environment().putAll(env);
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(60, TimeUnit.SECONDS));
        assertEquals(0, p.exitValue(), out);
        return out;
    }

    private static String setup(Path dir, String months) throws Exception {
        Map<String, String> env = months == null
            ? Map.of("PUPS_USER_ID", "Alice@Example.org", "PUPS_SESSION_ID", "s1")
            : Map.of("PUPS_USER_ID", "Alice@Example.org", "PUPS_SESSION_ID", "s1", "SLURM_PURGE_MONTHS", months);
        return run(dir, env, "bash", SCRIPTS.resolve("setup.sh").toString());
    }

    private static String read(Path p) throws IOException {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    @Test
    void theChosenMonthsGoIntoSlurmdbdConfAndAreTheDefaultOfTheNextLaunch(@TempDir Path dir) throws Exception {
        setup(dir, "3");
        assertTrue(read(dir.resolve("slurmdbd.conf")).contains("PurgeJobAfter=3months\n"));
        assertEquals("3", read(dir.resolve("purge-months")).trim());
        // a launch without a choice keeps the months of the last launch
        setup(dir, null);
        assertTrue(read(dir.resolve("slurmdbd.conf")).contains("PurgeJobAfter=3months\n"));
        // a new choice replaces them, at every launch
        setup(dir, "12");
        assertTrue(read(dir.resolve("slurmdbd.conf")).contains("PurgeJobAfter=12months\n"));
        assertEquals("12", read(dir.resolve("purge-months")).trim());
    }

    @Test
    void aFirstLaunchWithoutAChoiceKeepsSixMonths(@TempDir Path dir) throws Exception {
        setup(dir, null);
        assertTrue(read(dir.resolve("slurmdbd.conf")).contains("PurgeJobAfter=6months\n"));
    }

    @Test
    void theConfigurationNamesTheUserTheSessionAndKeepsTheSecretsPrivate(@TempDir Path dir) throws Exception {
        setup(dir, "6");
        String conf = read(dir.resolve("slurm.conf"));
        assertTrue(conf.contains("SlurmUser=alice_example.org\n"), conf);
        assertTrue(conf.contains("SlurmctldHost=pups-slurm-cluster-s1(10.0.0.5)\n"), conf);
        assertTrue(conf.contains("AuthType=auth/slurm\n"));
        assertFalse(conf.contains("jwt"), "no JWT: no way in from outside the Pod");
        assertEquals("10.0.0.5 s1", read(dir.resolve("ctld-addr")).trim());
        for (String secret : List.of("slurm.key", "db-pass", "slurmdbd.conf")) {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(
                Files.getPosixFilePermissions(dir.resolve(secret))), secret);
        }
        assertFalse(Files.exists(dir.resolve("slurm.conf.tmp")));
    }

    @Test
    void everyContainerPutsTheSamePathInPlaceWholeNamingItsUidAsTheUser(@TempDir Path dir) throws Exception {
        Path nss = dir.resolve("nss");
        String out = run(dir, Map.of("PUPS_USER_ID", "alice", "NSS_ROOT", nss.toString()), "bash", "-c",
            ". '" + SCRIPTS.resolve("lib.sh") + "'; identity slurmctld; echo \"PRELOAD=$NSS_WRAPPER_PASSWD\"");
        Path passwd = nss.resolve("passwd");
        assertTrue(out.contains("PRELOAD=" + passwd), out);
        String uid = new String(new ProcessBuilder("id", "-u").start().getInputStream().readAllBytes()).trim();
        List<String> lines = Files.readAllLines(passwd);
        List<String> ofUid = lines.stream().filter(l -> l.split(":")[2].equals(uid)).toList();
        assertEquals(1, ofUid.size(), "one line for the uid: " + ofUid);
        assertTrue(ofUid.get(0).startsWith("alice:x:" + uid + ":"), ofUid.get(0));
        try (var files = Files.list(nss)) {
            assertEquals(List.of("group", "passwd"), files.map(f -> f.getFileName().toString()).sorted().toList(),
                "written to a temporary file and moved: nothing else is left");
        }
    }
}
