package org.linphone.mediastream.video.capture.hwconf;

import java.util.ArrayList;
import java.util.List;

/** Receive-only SIP adapter. Camera permission must never cause SDK startup probes.
 * Local HA capture is owned exclusively by PanelCameraCapture, on viewer demand.
 * This replaces the pinned SDK's capability-probing class and preserves its ABI.
 */
public class AndroidCameraConfiguration {
 private static final AndroidCamera[] NONE=new AndroidCamera[0];
 public static AndroidCamera[] retrieveCameras(){return NONE;}
 public static boolean hasSeveralCameras(){return false;}
 public static boolean hasFrontCamera(){return false;}
 static AndroidCamera[] probeCamerasSDK5(){return NONE;}
 static AndroidCamera[] probeCamerasSDK9(){return NONE;}
 static AndroidCamera[] probeCamerasSDK21(){return NONE;}
 public static class AndroidCamera {
  public int id;public boolean frontFacing;public int orientation;public List<Size> resolutions;
  public AndroidCamera(int id,boolean front,List<Size> sizes,int orientation){this.id=id;frontFacing=front;resolutions=sizes;this.orientation=orientation;}
  public AndroidCamera(int id,boolean front,int orientation,List<android.hardware.Camera.Size> sizes){this.id=id;frontFacing=front;this.orientation=orientation;resolutions=new ArrayList<>();for(android.hardware.Camera.Size size:sizes)resolutions.add(new Size(size.width,size.height));}
  public static class Size {public final int width,height;public Size(int width,int height){this.width=width;this.height=height;}}
 }
}
