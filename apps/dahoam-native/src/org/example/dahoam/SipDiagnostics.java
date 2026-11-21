package org.example.dahoam;

import android.content.Context;
import android.os.*;
import org.json.*;
import org.linphone.core.*;

/** Emulator-only native engine check: no accounts, no SIP transports, no media. */
final class SipDiagnostics {
    static void run(Context context) {
        if (!Build.FINGERPRINT.contains("generic")&&!Build.MODEL.contains("sdk")&&!Build.PRODUCT.contains("sdk")) return;
        if (!SipService.test(context)) return;
        new Handler(Looper.getMainLooper()).postDelayed(()->{
            Core core=null;
            JSONObject result=new JSONObject();
            try {
                if (SipService.instance!=null&&SipService.instance.hasCore()) throw new IllegalStateException();
                Factory f=Factory.instance();
                f.enableLogcatLogs(false);
                f.getLoggingService().setLogLevelMask(0);
                f.getLoggingService().setStackTraceDumpsEnabled(false);
                core=f.createCoreWithConfig(f.createConfigFromString("[sip]\nsip_port=0\nsip_tcp_port=0\nsip_tls_port=0\nstore_auth_info=0\n[storage]\nuri=null\n"),
                        context.getApplicationContext());
                core.setAutoIterateEnabled(false);
                core.setNetworkReachable(false);
                core.setVideoCaptureEnabled(false);
                core.setVideoDisplayEnabled(false);
                core.setNativeRingingEnabled(false);
                core.setRing(null);
                core.setRingback(null);
                Transports transports=f.createTransports();
                transports.setUdpPort(0);
                transports.setTcpPort(0);
                transports.setTlsPort(0);
                transports.setDtlsPort(0);
                core.setTransports(transports);
                core.start();
                Transports used=core.getTransportsUsed();
                boolean closed=used.getUdpPort()==0&&used.getTcpPort()==0&&used.getTlsPort()==0&&used.getDtlsPort()==0;
                result.put("passed", closed&&core.getAccountList().length==0&&core.getAudioPayloadTypes().length>0)
                        .put("no_accounts", core.getAccountList().length==0).put("no_transports", closed)
                        .put("audio_codecs", core.getAudioPayloadTypes().length).put("video_codecs", core.getVideoPayloadTypes().length)
                        .put("test_mode", true);
            } catch (Throwable error) {
                try {
                    result.put("passed", false).put("error_class", error.getClass().getSimpleName());
                } catch (Exception ignored) {
                    Logs.ignored("SipDiagnostics.run", ignored);
                }
            }
            finally {
                if (core!=null) try {
                    core.stop();
                } catch (Throwable ignored) {
                    Logs.ignored("SipDiagnostics.run", ignored);
                }
            }
            final JSONObject report=result;
            new Thread(()->{
                try {
                    new Store(context).write("sip-engine-check.json", report);
                } catch (Exception ignored) {
                    Logs.ignored("SipDiagnostics.run", ignored);
                }
            }, "sip-native-check").start();
        }, 2000);
    }
}
