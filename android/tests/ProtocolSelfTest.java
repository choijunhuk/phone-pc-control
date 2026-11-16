package com.phonepc.control;

final class ProtocolSelfTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        check(Host.address("192.168.0.10").equals("https://192.168.0.10:8443"));
        check(Host.address("https://[::1]:8443").equals("https://[::1]:8443"));
        for (String invalid : new String[]{"http://example.com", "https://user@example.com", "https://example.com/path", "https://example.com?x=y", "https://example.com:0"}) {
            try { Host.address(invalid); throw new AssertionError(invalid); } catch (IllegalArgumentException expected) { }
        }
        check(Host.fingerprint("ab:".repeat(31) + "ab").equals("AB".repeat(32)));
        try { Host.fingerprint("abc"); throw new AssertionError(); } catch (IllegalArgumentException expected) { }
        float[] center = TouchMath.normalized(100, 100, 200, 200, 200, 100);
        check(Math.abs(center[0] - .5f) < .001f && Math.abs(center[1] - .5f) < .001f);
        check(TouchMath.normalized(100, 10, 200, 200, 200, 100) == null);
        float remainder = .6f; int first = TouchMath.delta(remainder); remainder -= first; remainder += .6f;
        check(first == 0 && TouchMath.delta(remainder) == 1);
        check(TouchMath.delta(5000) == 1920 && TouchMath.delta(-5000) == -1920);
    }
}
