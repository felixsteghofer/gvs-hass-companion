package org.example.dahoam;

import android.graphics.*;
import android.hardware.Camera;
import android.opengl.*;
import android.os.*;
import java.io.ByteArrayOutputStream;
import java.util.List;

/** Camera1 capture for the S7 legacy HAL. No camera, EGL context or encoding while idle. */
@SuppressWarnings("deprecation")
final class PanelCameraCapture {
    interface Listener {
        boolean canSend();
        void frame(String stream, long sequence, byte[] jpeg);
        void state(boolean active, boolean error);
    }

    private final Listener listener;
    private HandlerThread thread;
    private Handler worker;
    private volatile String stream="";
    private volatile long deadline;
    private volatile int generation;
    private boolean closed;
    private Camera camera;
    private SurfaceTexture texture;
    private EGLDisplay display;
    private EGLContext eglContext;
    private EGLSurface surface;
    private int textureName, width, height;
    private long lastFrame, sequence;
    private boolean error;
    PanelCameraCapture(Listener listener) {
        this.listener=listener;
    }

    synchronized void command(String action, String id) {
        if (closed) return;
        if (action.equals("renew")) {
            if (id.equals(stream)) deadline=SystemClock.elapsedRealtime()+7000;
            return;
        }
        if (action.equals("stop")) {
            if (id.equals(stream)) stop();
            return;
        }
        if (!action.equals("start")||!id.matches("[a-f0-9]{16}")) return;
        if (id.equals(stream)) {
            deadline=SystemClock.elapsedRealtime()+7000;
            return;
        }
        stream=id;
        deadline=SystemClock.elapsedRealtime()+7000;
        final int expected=++generation;
        if (thread==null) {
            thread=new HandlerThread("dahoam-camera");
            thread.start();
            worker=new Handler(thread.getLooper());
        }
        worker.post(()->{
            release();
            if (!current(expected)) return;
            try {
                open(expected);
            } catch (Exception|LinkageError failure) {
                error=true;
                release();
                listener.state(false, true);
                android.util.Log.w("DahoamCamera", "capture_start_failed="+failure.getClass().getSimpleName());
            }
        });
    }

    private boolean current(int expected) {
        return generation==expected&&!stream.isEmpty()&&SystemClock.elapsedRealtime()<deadline;
    }

    synchronized void stop() {
        stream="";
        deadline=0;
        generation++;
        if (worker!=null) worker.post(()->{
            error=false;
            release();
            listener.state(false, false);
        });
    }

    synchronized void close() {
        stop();
        closed=true;
        if (thread!=null) {
            worker.post(()->thread.quitSafely());
        }
    }

    private void open(final int expected) throws Exception {
        // Only this demand path may open local capture; SIP never probes the camera.
        camera=Camera.open(0);
        Camera.Parameters parameters=camera.getParameters();
        Camera.Size chosen=null;
        for (Camera.Size size:parameters.getSupportedPreviewSizes()) if (size.width<=640&&size.height<=480
                &&(chosen==null||size.width*size.height>chosen.width*chosen.height)) chosen=size;
        if (chosen==null) throw new IllegalStateException("No bounded preview size");
        width=chosen.width;
        height=chosen.height;
        parameters.setPreviewSize(width, height);
        parameters.setPreviewFormat(ImageFormat.NV21);
        List<Integer> rates=parameters.getSupportedPreviewFrameRates();
        if (rates!=null&&!rates.isEmpty()) {
            int rate=30;
            for (int candidate:rates) if (candidate>0&&candidate<rate) rate=candidate;
            parameters.setPreviewFrameRate(rate);
        }
        camera.setParameters(parameters);
        createSurface();
        camera.setPreviewTexture(texture);
        camera.setErrorCallback((code, source)->{
            if (current(expected)) {
                error=true;
                release();
                listener.state(false, true);
            }
        });
        lastFrame=0;
        sequence=0;
        error=false;
        camera.setPreviewCallbackWithBuffer((data, source)->{
            try {
                if (camera!=source) return;
                if (!current(expected)) {
                    release();
                    listener.state(false, false);
                    return;
                }
                long now=SystemClock.elapsedRealtime();
                if (now-lastFrame<200||!listener.canSend()) return;
                lastFrame=now;
                ByteArrayOutputStream output=new ByteArrayOutputStream(65536);
                if (new YuvImage(data, ImageFormat.NV21, width, height, null).compressToJpeg(new Rect(0, 0, width, height), 55, output)) {
                    byte[] jpeg=output.toByteArray();
                    if (jpeg.length<=196608&&current(expected)) listener.frame(stream, sequence++, jpeg);
                }
            } catch (Exception|LinkageError failure) {
                error=true;
                release();
                listener.state(false, true);
            }
            finally {
                if (camera==source) try {
                    source.addCallbackBuffer(data);
                } catch (RuntimeException ignored) {
                    Logs.ignored("PanelCameraCapture.open", ignored);
                }
            }
        });
        int bytes=width*height*3/2;
        camera.addCallbackBuffer(new byte[bytes]);
        camera.addCallbackBuffer(new byte[bytes]);
        camera.startPreview();
        listener.state(true, false);
        android.util.Log.i("DahoamCamera", "capture_active=true size="+width+"x"+height+" max_fps=5");
        worker.postDelayed(new Runnable() {
            public void run() {
                if (!current(expected)) {
                    if (generation==expected) {
                        release();
                        listener.state(false, false);
                    }
                    return;
                }
                worker.postDelayed(this, 1000);
            }
        }, 1000);
    }

    private void createSurface() {
        display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version=new int[2];
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) throw new IllegalStateException("EGL init");
        int[] configAttributes={EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE,
                EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
        EGLConfig[] configs=new EGLConfig[1];
        int[] count=new int[1];
        if (!EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, 1, count, 0)
                ||count[0]<1) throw new IllegalStateException("EGL config");
        eglContext=EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        surface=EGL14.eglCreatePbufferSurface(display, configs[0], new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        if (!EGL14.eglMakeCurrent(display, surface, surface, eglContext)) throw new IllegalStateException("EGL current");
        int[] names=new int[1];
        GLES20.glGenTextures(1, names, 0);
        textureName=names[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureName);
        texture=new SurfaceTexture(textureName);
        texture.setOnFrameAvailableListener(value->{
            if (texture==value) try {
                value.updateTexImage();
            } catch (RuntimeException ignored) {
                Logs.ignored("PanelCameraCapture.createSurface", ignored);
            }
        }, worker);
    }

    private void release() {
        boolean wasActive=camera!=null;
        if (camera!=null) {
            try {
                camera.setPreviewCallbackWithBuffer(null);
                camera.stopPreview();
            } catch (RuntimeException ignored) {
                Logs.ignored("PanelCameraCapture.release", ignored);
            }
            try {
                camera.release();
            } catch (RuntimeException ignored) {
                Logs.ignored("PanelCameraCapture.release", ignored);
            }
            camera=null;
        }
        if (texture!=null) {
            texture.release();
            texture=null;
        }
        if (display!=null) {
            if (textureName!=0) GLES20.glDeleteTextures(1, new int[]{textureName}, 0);
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surface!=null) EGL14.eglDestroySurface(display, surface);
            if (eglContext!=null) EGL14.eglDestroyContext(display, eglContext);
            EGL14.eglTerminate(display);
            display=null;
            surface=null;
            eglContext=null;
            textureName=0;
        }
        if (wasActive) android.util.Log.i("DahoamCamera", "capture_active=false");
    }
}
