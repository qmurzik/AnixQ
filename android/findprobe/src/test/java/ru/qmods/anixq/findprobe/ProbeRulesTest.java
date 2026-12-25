package ru.qmods.anixq.findprobe;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProbeRulesTest {
 @Test public void onlyFindAnimePages() {
  assertTrue(ProbeRules.findAnimePage("https://22.findanime.me/catalog"));
  assertFalse(ProbeRules.findAnimePage("https://findanime.me.evil.example/"));
  assertFalse(ProbeRules.findAnimePage("http://findanime.me/"));
  assertFalse(ProbeRules.findAnimePage("https://findanime.me@evil.example/"));
  assertFalse(ProbeRules.findAnimePage("https://findanime.me/?token=a"));
 }
 @Test public void mediaFormats() {
  assertEquals("application/x-mpegURL", ProbeRules.mediaMime("https://example.org/test.m3u8?x=1",0));
  assertEquals("application/dash+xml", ProbeRules.mediaMime("https://example.org/test.mpd",0));
  assertEquals("video/mp4", ProbeRules.mediaMime("https://example.org/test.mp4",0));
  assertEquals("video/mp4", ProbeRules.mediaMime("https://example.org/signed",3));
  assertNull(ProbeRules.mediaMime("https://example.org/page",0));
  assertNull(ProbeRules.mediaMime("file:///tmp/test.mp4",3));
 }
 @Test public void httpStatusDoesNotPromisePlayback() {
  assertTrue(ProbeRules.status(200).contains("не подтверждает видео"));
  assertTrue(ProbeRules.status(404).contains("не найдена"));
 }
}
