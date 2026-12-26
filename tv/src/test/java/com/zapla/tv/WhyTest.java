package com.zapla.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.PlaybackException;
import org.junit.Test;

public class WhyTest {
    @Test public void httpStatusesMapToPlainKinds() {
        int bad = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS;
        assertEquals(Why.Kind.DENIED, Why.classify(bad, 403, "cdn.example.com"));
        assertEquals(Why.Kind.DENIED, Why.classify(bad, 401, "cdn.example.com"));
        assertEquals(Why.Kind.GONE, Why.classify(bad, 404, "cdn.example.com"));
        assertEquals(Why.Kind.SERVER, Why.classify(bad, 503, "cdn.example.com"));
    }

    @Test public void networkFailureBlamesThePhoneOnlyForLocalHosts() {
        int failed = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED;
        assertEquals(Why.Kind.PHONE_UNREACHABLE, Why.classify(failed, 0, "192.168.1.20"));
        assertEquals(Why.Kind.PHONE_UNREACHABLE, Why.classify(failed, 0, "172.20.0.4"));
        assertEquals(Why.Kind.NO_NETWORK, Why.classify(failed, 0, "cdn.example.com"));
        assertEquals(Why.Kind.NO_NETWORK, Why.classify(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, 0, null));
    }

    @Test public void drmDecoderParsingAndLive() {
        assertEquals(Why.Kind.DRM, Why.classify(PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED, 0, null));
        assertEquals(Why.Kind.DECODER, Why.classify(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, 0, null));
        assertEquals(Why.Kind.DECODER, Why.classify(PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES, 0, null));
        assertEquals(Why.Kind.BROKEN, Why.classify(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, 0, null));
        assertEquals(Why.Kind.LIVE_BEHIND, Why.classify(PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW, 0, null));
        assertEquals(Why.Kind.OTHER, Why.classify(PlaybackException.ERROR_CODE_UNSPECIFIED, 0, null));
    }

    @Test public void localHosts() {
        assertTrue(Why.isLocal("10.0.0.5"));
        assertTrue(Why.isLocal("phone.local"));
        assertFalse(Why.isLocal("172.32.0.1"));
        assertFalse(Why.isLocal("example.org"));
    }

    @Test public void everyKindHasWords() {
        for (Why.Kind k : Why.Kind.values()) {
            assertFalse(Why.title(k).isEmpty());
            assertFalse(Why.advice(k).isEmpty());
        }
    }
}
