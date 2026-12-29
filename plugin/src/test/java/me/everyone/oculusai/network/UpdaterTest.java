package me.everyone.oculusai.network;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("update checks")
class UpdaterTest {
    @Test void cleanupOnlyTargetsOlderCopiesOfThisPlugin() {
        assertTrue(Updater.obsoleteJar("OculusAI", "me.everyone.oculusai.OculusAI", "2.11.36", "2.11.37"));
        assertFalse(Updater.obsoleteJar("Other", "me.everyone.oculusai.OculusAI", "1.0", "2.0"));
        assertFalse(Updater.obsoleteJar("OculusAI", "other.Main", "1.0", "2.0"));
        assertFalse(Updater.obsoleteJar("OculusAI", "me.everyone.oculusai.OculusAI", "2.11.37", "2.11.37"));
        assertFalse(Updater.obsoleteJar("OculusAI", "me.everyone.oculusai.OculusAI", "2.11.38", "2.11.37"));
        assertFalse(Updater.obsoleteJar("OculusAI", "me.everyone.oculusai.OculusAI", null, "2.11.37"));
    }

    @Test
    @DisplayName("a higher version is newer, component by component")
    void ordersVersions() {
        assertTrue(Updater.newer("1.3.8", "1.3.7"));
        assertTrue(Updater.newer("1.4.0", "1.3.99"));
        assertTrue(Updater.newer("2.0", "1.9.9"));
        assertTrue(Updater.newer("1.3.8.1", "1.3.8"));
    }

    @Test
    @DisplayName("test builds sit between two releases")
    void testBuildsSitBetweenReleases() {
        assertTrue(Updater.newer("2.13.2.1", "2.13.2"));
        assertTrue(Updater.newer("2.13.2.2", "2.13.2.1"));
        assertTrue(Updater.newer("2.13.3", "2.13.2.9"));
    }

    @Test
    @DisplayName("only the service puts a server on the test channel")
    void testChannelComesFromTheService() {
        var answer = new com.google.gson.JsonObject();
        assertFalse(Updater.onTestChannel(null));
        assertFalse(Updater.onTestChannel(answer));
        answer.addProperty("channel", "stable");
        assertFalse(Updater.onTestChannel(answer));
        answer.addProperty("channel", "test");
        assertTrue(Updater.onTestChannel(answer));
    }

    @Test
    @DisplayName("the same or older version is not newer")
    void refusesSameOrOlder() {
        assertFalse(Updater.newer("1.3.7", "1.3.7"));
        assertFalse(Updater.newer("1.3.7", "1.3.8"));
        assertFalse(Updater.newer("1.3", "1.3.0"));
        assertFalse(Updater.newer("1.2.9", "1.10.0"));
    }

    @Test
    @DisplayName("a version that cannot be parsed is never newer")
    void malformedIsNeverNewer() {
        assertFalse(Updater.newer("", "1.3.7"));
        assertFalse(Updater.newer("latest", "1.3.7"));
        assertFalse(Updater.newer("1.3.x", "1.3.7"));
        assertFalse(Updater.newer("../../etc", "1.3.7"));
        assertFalse(Updater.newer("1.3.8", "not-a-version"));
    }

    @Test
    @DisplayName("a pre-release suffix is compared on its numbers")
    void suffixIgnored() {
        assertTrue(Updater.newer("1.3.8-rc1", "1.3.7"));
        assertFalse(Updater.newer("1.3.7-rc1", "1.3.7"));
    }

    @Test
    @DisplayName("release notes are trimmed to one chat line")
    void notesAreOneLine() {
        assertEquals("Faster windows", Updater.firstLine("Faster windows\nand a fix"));
        assertEquals("Faster windows", Updater.firstLine("  Faster windows  "));
        assertEquals("", Updater.firstLine(null));
        assertEquals("", Updater.firstLine("   "));
        assertEquals(120, Updater.firstLine("x".repeat(400)).length());
    }

    @Test
    @DisplayName("only https on the allowed hosts is trusted")
    void trustsOnlyTheAllowlist() {
        assertTrue(Updater.trusted(
                "https://github.com/gobgolaxi/OculusAI/releases/download/v1.3.8/OculusAI.jar"));
        assertTrue(Updater.trusted("https://objects.githubusercontent.com/x.jar"));
        assertTrue(Updater.trusted("https://release-assets.githubusercontent.com/x.jar"));
        assertTrue(Updater.trusted("https://oculusai.space/downloads/OculusAI.jar"));

        assertFalse(Updater.trusted("https://github.com/someone/else/releases/download/v9/OculusAI.jar"));
        assertFalse(Updater.trusted(
                "https://github.com/gobgolaxi/OculusAI/releases/download/../../../../someone/else/x.jar"));
        assertFalse(Updater.trusted("http://github.com/x.jar"));
        assertFalse(Updater.trusted("https://evil.example/x.jar"));
        assertFalse(Updater.trusted("file:///tmp/x.jar"));
        assertFalse(Updater.trusted(""));
    }

    @Test
    @DisplayName("a host that merely contains an allowed name is not trusted")
    void refusesLookalikeHosts() {
        assertFalse(Updater.trusted("https://github.com.evil.example/x.jar"));
        assertFalse(Updater.trusted("https://notgithub.com/x.jar"));
        assertFalse(Updater.trusted("https://evil.example/?u=github.com/x.jar"));
        assertFalse(Updater.trusted("https://evil.example/#github.com"));
        assertFalse(Updater.trusted("https://user@evil.example/x.jar"));
    }
}
