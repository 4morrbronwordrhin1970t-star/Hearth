package com.sal7one.common_jni.syntax;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

public final class UdpipeNative {
    static { System.loadLibrary("hearth_udpipe"); }
    private native int protocolVersion();
    private native byte[] analyze(byte[] path, byte[] text);
    private static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private void expectFailure(byte[] path, byte[] text) {
        try { analyze(path, text); throw new AssertionError("Invalid input accepted"); }
        catch (IllegalStateException expected) {
            if (expected.getMessage() == null || expected.getMessage().isEmpty())
                throw new AssertionError("JNI error lost its message");
        }
    }
    public static void main(String[] args) {
        var nativeAdapter = new UdpipeNative();
        if (nativeAdapter.protocolVersion() != 1) throw new AssertionError("Protocol mismatch");
        nativeAdapter.expectFailure(utf8("/nonexistent/hearth-model.udpipe"), utf8("Hello"));
        nativeAdapter.expectFailure(utf8("/nonexistent/hearth-model.udpipe"), new byte[0]);
        nativeAdapter.expectFailure(utf8("/nonexistent/hearth-model.udpipe"), new byte[4097]);
        nativeAdapter.expectFailure(utf8("bad\000path"), utf8("Hello"));
        if (args.length % 3 != 0) throw new IllegalArgumentException("Expected path/text/expected lemma triples");
        for (int i=0; i<args.length; i+=3) {
            var result = new String(nativeAdapter.analyze(utf8(Path.of(args[i]).toAbsolutePath().toString()), utf8(args[i+1])), StandardCharsets.UTF_8);
            if (!result.contains("\t"+args[i+2]+"\t")) throw new AssertionError("Missing expected lemma: "+args[i+2]+"\n"+result);
            if (!result.contains("\t0\troot\t")) throw new AssertionError("Missing dependency root");
            System.out.println("Native UDPipe inference: "+Path.of(args[i]).getFileName());
        }
        System.out.println("UDPipe JNI protocol, UTF-8, error contract and "+args.length/3+" real models PASS");
    }
}
