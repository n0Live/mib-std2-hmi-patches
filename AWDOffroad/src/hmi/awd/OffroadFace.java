package hmi.awd;

import de.vw.mib.graphics.Color;
import de.vw.mib.graphics.Graphics3D;
import de.vw.mib.graphics.Insets;
import de.vw.mib.graphics.Rectangle;
import de.vw.mib.graphics.drawable.image.ImageDrawable;
import de.vw.mib.graphics.drawable.image.ScaleImageDrawable;
import de.vw.mib.graphics.image.BufferImage;
import de.vw.mib.graphics.image.Image;
import de.vw.mib.graphics.image.ImageFormat;
import de.vw.mib.timer.Timer;
import de.vw.mib.widgets.AbstractWidget;
import de.vw.mib.widgets.internal.ServiceManager;
import de.vw.mib.widgets.models.InstrumentsModel;
import de.vw.mib.widgets.models.ViewModel;
import de.vw.mib.widgets.models.WidgetModel;
import de.vw.mib.widgets.ui.AbstractWidgetUI;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/** Renders the dial layers and animates the horizon independently of its numeric labels. */
final class OffroadFace extends AbstractWidget {
    static final int SIZE=128;
    static final int LEVEL_LINE=56;
    static final int DRIVETRAIN=100;
    static final int REFERENCE=101;
    static final int BEZEL=102;
    static final int WHEEL=103;
    static final int LEFT_WHEEL_X=95, RIGHT_WHEEL_X=162, FRONT_WHEEL_Y=82;
    private static final int ARTWORK_SIZE=256;
    private static final int WHEEL_SIZE=64;
    private static final int RANGE=56; // Half pixels in SIZE coordinates.
    private static final int MOTION_MS=420;
    private static final BufferImage[] HORIZONS=new BufferImage[RANGE*2+1];
    private static final BufferImage[] FIXED=new BufferImage[4];
    private static final long RIM_TEXTURE_PREFIX=0x4157445200000000L;
    private static final BufferImage[] STOCK_BACKGROUNDS=new BufferImage[2];
    private static final BufferImage[] RIMS=new BufferImage[2];
    private static long nextRimTexture;
    private final int kind;
    private float pitch, roll;
    private float startPitch, targetPitch, startRoll, targetRoll;
    private long motionStarted;
    private Timer animation;

    OffroadFace(int kind, int size, int x, int y) {
        init(false,255,true,null,true,size,false,"OffroadFace",0,new Insets(),true,size,x,y);
        this.kind=kind;
        setUI(new FaceUI());
    }

    void setAttitude(double percent, float rollDegrees) {
        float offset=gradeOffset(percent)*0.5f;
        float angle=Float.isNaN(rollDegrees) ? 0 : rollDegrees;
        if (offset==targetPitch && angle==targetRoll) return;
        startPitch=pitch;
        startRoll=roll;
        targetPitch=offset;
        targetRoll=angle;
        motionStarted=System.currentTimeMillis();
        repaint();
    }

    private void startMotion() {
        if (animation==null) {
            animation=ServiceManager.timerManager.createTimer("AWD horizon",33,true,new Runnable() {
                public void run() { advanceMotion(); }
            },ServiceManager.eventDispatcher);
        }
        if (!animation.isRunning()) animation.start();
    }

    private void advanceMotion() {
        if (animation==null || !animation.isRunning()) return;
        long elapsed=System.currentTimeMillis()-motionStarted;
        float fraction=elapsed<0 ? 1 : Math.min(1,elapsed/(float)MOTION_MS);
        float eased=ease(fraction);
        pitch=startPitch+(targetPitch-startPitch)*eased;
        roll=startRoll+(targetRoll-startRoll)*eased;
        repaint();
        if (fraction==1) animation.stop();
    }

    static float ease(float fraction) { return fraction*fraction*(3-2*fraction); }

    public void deActivate() {
        if (animation!=null) animation.stop();
        super.deActivate();
    }

    public void deInit() {
        if (animation!=null) animation.stop();
        animation=null;
        super.deInit();
    }

    static int gradeOffset(double percent) {
        if (Double.isNaN(percent)) return 0;
        int pixels=(int)Math.round((percent<0 ? -1 : 1)*18*Math.log(1+Math.abs(percent)/1.5));
        return Math.max(-RANGE,Math.min(RANGE,pixels));
    }

    static float rollLabelY(int offset) { return LEVEL_LINE+offset*0.5f-7; }

    static int rollLabelX(int offset) {
        float dy=Math.abs(rollLabelY(offset)-SIZE/2)+5;
        return SIZE/2+(int)Math.sqrt(60*60-dy*dy)-12;
    }

    void rotateHorizon(Graphics3D graphics,int size) {
        if (roll==0) return;
        float center=size*0.5f;
        graphics.translateMatrix(Graphics3D.MATRIX_VIEW,center,center,0);
        graphics.rotateMatrix(Graphics3D.MATRIX_VIEW,-roll,0,0,1);
        graphics.translateMatrix(Graphics3D.MATRIX_VIEW,-center,-center,0);
    }

    int offset() { return Math.round(pitch*2); }

    private static synchronized BufferImage texture(int face) {
        boolean fixed=face>=DRIVETRAIN;
        BufferImage cached=fixed ? FIXED[face-DRIVETRAIN] : HORIZONS[face+RANGE];
        if (cached!=null) return cached;
        byte[] rgba=rgba(face);
        ByteBuffer pixels=ByteBuffer.allocateDirect(rgba.length);
        pixels.put(rgba);
        pixels.position(0);
        long id=0x4157444700000000L | (face+RANGE);
        int side=textureSize(face);
        BufferImage image=new BufferImage(id,pixels,ImageFormat.FORMAT_RGBA8,side,side,false);
        if (fixed) FIXED[face-DRIVETRAIN]=image;
        else HORIZONS[face+RANGE]=image;
        return image;
    }

    static int textureSize(int face) {
        return face==WHEEL ? WHEEL_SIZE : face>=DRIVETRAIN ? ARTWORK_SIZE : SIZE;
    }

    static int drivetrainSize(int width,int height) { return Math.min(width,height)*200/254; }

    static synchronized BufferImage rimLayer(int layer,BufferImage source) {
        if (source==null || (source.getId()&0xffffffff00000000L)==RIM_TEXTURE_PREFIX) return source;
        if (source!=STOCK_BACKGROUNDS[layer]) {
            RIMS[layer]=cropRim(source,RIM_TEXTURE_PREFIX | ++nextRimTexture);
            STOCK_BACKGROUNDS[layer]=source;
        }
        return RIMS[layer];
    }

    private static BufferImage cropRim(BufferImage source,long id) {
        int stride;
        switch (source.getImageFormat()) {
            case ImageFormat.FORMAT_RGBA8: stride=4; break;
            case ImageFormat.FORMAT_GRAYSCALE8_ALPHA8:
            case ImageFormat.FORMAT_RGBA5551:
            case ImageFormat.FORMAT_RGBA4: stride=2; break;
            default: return null;
        }
        int width=source.getWidth(), height=source.getHeight();
        ByteBuffer original=source.getBuffer();
        int bytes=source.getByteSize();
        if (original==null || width<=0 || height<=0 || bytes!=width*height*stride
                || bytes>original.limit()) return null;
        ByteBuffer rim=ByteBuffer.allocateDirect(bytes);
        double sx=254.0/width, sy=254.0/height;
        // At the native size the scale ends at radius 90 and the bezel starts at 99.
        for (int y=0; y<height; y++) {
            double dy=(y+0.5)*sy-127;
            for (int x=0; x<width; x++) {
                double dx=(x+0.5)*sx-127;
                if (dx*dx+dy*dy<95*95) continue;
                int at=(y*width+x)*stride;
                for (int b=0; b<stride; b++) rim.put(at+b,original.get(at+b));
            }
        }
        return new BufferImage(id,rim,source.getImageFormat(),width,height,false);
    }

    static byte[] rgba(int face) {
        if (face==DRIVETRAIN || face==WHEEL) return artwork(face);
        int side=textureSize(face);
        float step=(float)SIZE/side;
        byte[] pixels=new byte[side*side*4];
        for (int row=0; row<side; row++) for (int col=0; col<side; col++) {
            float x=(col+0.5f)*step, y=(row+0.5f)*step;
            float dx=x-SIZE/2, dy=y-SIZE/2;
            int color,alpha;
            if (face==REFERENCE) {
                alpha=referenceAlpha(dx,y,step);
                color=y<72 ? 0xffce43 : 0x354f66;
            } else {
                float radius=(float)Math.sqrt(dx*dx+dy*dy);
                if (face==BEZEL) {
                    alpha=coverage(0.69f-Math.abs(radius-63),step);
                    color=mix(0x617887,0xf0f4fb,Math.round(Math.min(1,Math.abs(dy)/60)*255));
                } else {
                    alpha=coverage(62.8f-radius,step);
                    color=horizonPixel(dx,y,face,step);
                }
            }
            int at=(row*side+col)*4;
            // Extend the edge color into transparent texels to prevent dark fringes with bilinear sampling.
            pixels[at]=(byte)(color>>16);
            pixels[at+1]=(byte)(color>>8);
            pixels[at+2]=(byte)color;
            pixels[at+3]=(byte)alpha;
        }
        return pixels;
    }

    private static byte[] artwork(int face) {
        String name=face==WHEEL ? "front-wheel" : "drivetrain";
        InputStream resource=OffroadFace.class.getResourceAsStream("/hmi/awd/"+name+".rgba");
        if (resource==null) throw new IllegalStateException("AWD artwork resource missing");
        try {
            int length=textureSize(face)*textureSize(face)*4;
            byte[] pixels=DiagnosticFiles.read(resource,length);
            if (pixels.length!=length) throw new IOException("AWD artwork length mismatch");
            return pixels;
        } catch (IOException e) {
            throw new IllegalStateException(e.toString());
        }
    }

    private static int referenceAlpha(float dx,float y,float step) {
        float ax=Math.abs(dx);
        if (y>=72) {
            float cornerX=Math.max(0,ax-29);
            float cornerY=Math.max(0,Math.abs(y-93)-8);
            return coverage(3-(float)Math.sqrt(cornerX*cornerX+cornerY*cornerY),step);
        }
        if (ax>35+step) return 0;
        float line=LEVEL_LINE+Math.max(0,10-ax)*0.5f;
        return coverage(Math.min(35-ax,0.85f-Math.abs(y-line)),step);
    }

    private static int horizonPixel(float dx,float y,int offset,float step) {
        float difference=y-(LEVEL_LINE+offset*0.5f);
        float distance=Math.abs(difference);
        int ground=mix(0x26476a,0x604735,coverage(difference,step));
        int mark=Math.max(coverage(Math.min(12-Math.abs(dx),0.55f-Math.abs(distance-12)),step),
                coverage(Math.min(8-Math.abs(dx),0.55f-Math.abs(distance-24)),step));
        return mix(mix(ground,0xb8c4cb,mark),0xe6edf5,coverage(0.78f-distance,step));
    }

    private static int coverage(float distance,float step) {
        return Math.round(255*Math.max(0,Math.min(1,0.5f+distance/step)));
    }

    private static int mix(int first,int second,int alpha) {
        int keep=255-alpha;
        int rb=((first&0xff00ff)*keep+(second&0xff00ff)*alpha+0x800080) >>> 8;
        int g=((first&0xff00)*keep+(second&0xff00)*alpha+0x8000) >>> 8;
        return (rb&0xff00ff)|(g&0xff00);
    }

    private static ImageDrawable createDrawable(Graphics3D graphics) {
        ImageDrawable drawable=graphics.getDrawableManager().createImageDrawable();
        drawable.setImageFilter(ImageDrawable.IMAGE_FILTER_LINEAR);
        return drawable;
    }

    private static void setImage(ImageDrawable drawable,BufferImage image) {
        drawable.setImage(image);
        drawable.setSourceWidth(image.getWidth());
        drawable.setSourceHeight(image.getHeight());
    }

    private static void prepareDrawable(ImageDrawable drawable,int width,int height,float alpha) {
        drawable.setDestinationWidth(width);
        drawable.setDestinationHeight(height);
        drawable.setColor(Color.WHITE.getCurrentColor());
        drawable.setAlpha(alpha);
    }

    private static final class FaceUI extends AbstractWidgetUI {
        private ImageDrawable drawable;
        private int current=Integer.MIN_VALUE;
        private boolean failed;

        public void paint(Graphics3D graphics,ViewModel view,WidgetModel model,
                          Rectangle clip,Rectangle bounds,float alpha) {
            if (alpha<=0 || failed) return;
            OffroadFace dial=(OffroadFace)model;
            int requested=dial.kind>=DRIVETRAIN ? dial.kind : dial.offset();
            try {
                if (dial.pitch!=dial.targetPitch || dial.roll!=dial.targetRoll) dial.startMotion();
                if (drawable==null) drawable=createDrawable(graphics);
                if (requested!=current) {
                    setImage(drawable,texture(requested));
                    current=requested;
                }
                prepareDrawable(drawable,model.get_width(),model.get_height(),alpha);
                if (dial.roll==0) drawable.draw();
                else {
                    graphics.pushMatrix(Graphics3D.MATRIX_VIEW);
                    try {
                        dial.rotateHorizon(graphics,model.get_width());
                        drawable.draw();
                    } finally { graphics.popMatrix(Graphics3D.MATRIX_VIEW); }
                }
            } catch (RuntimeException e) {
                failed=true;
            } catch (LinkageError e) {
                failed=true;
            }
        }

        public void deInit() {
            if (drawable!=null) drawable.dispose();
            drawable=null;
            current=Integer.MIN_VALUE;
            failed=false;
            super.deInit();
        }
    }

    // Keep custom UIs out of CloneData: stock clone UIs return to a shared pool by type ID.
    static final class Drivetrain extends AbstractWidget {
        private float steering;

        Drivetrain(InstrumentsModel frame) {
            init(false,255,true,null,true,frame.get_height(),false,"OffroadDrivetrain",0,
                    new Insets(),true,frame.get_width(),frame.get_x(),frame.get_y());
            setUI(new DrivetrainUI(frame));
        }

        void setSteering(float degrees) {
            if (degrees==steering) return;
            steering=degrees;
            repaint();
        }
    }

    private static final class DrivetrainUI extends AbstractWidgetUI {
        private final InstrumentsModel skin;
        private ScaleImageDrawable background,foreground;
        private ImageDrawable body,frontWheel;
        private boolean failed;

        DrivetrainUI(InstrumentsModel skin) { this.skin=skin; }

        public void paint(Graphics3D g,ViewModel view,WidgetModel widget,Rectangle clip,Rectangle bounds,float alpha) {
            if (alpha<=0 || failed) return;
            Drivetrain model=(Drivetrain)widget;
            int size=drivetrainSize(model.get_width(),model.get_height());
            int left=(model.get_width()-size)/2;
            int top=(model.get_height()-size)/2;
            try {
                if (body==null) {
                    body=createDrawable(g);
                    setImage(body,texture(DRIVETRAIN));
                    frontWheel=createDrawable(g);
                    setImage(frontWheel,texture(WHEEL));
                }
                background=paintSkinLayer(g,model,background,skin.get_backgroundImage(),skin.get_backgroundColor(),alpha,true);
                prepareDrawable(body,size,size,alpha);
                body.draw(left,top);

                float scale=(float)size/ARTWORK_SIZE;
                int side=Math.round(scale*WHEEL_SIZE);
                prepareDrawable(frontWheel,side,side,alpha);
                float y=top+scale*FRONT_WHEEL_Y;
                paintWheel(g,left+scale*LEFT_WHEEL_X,y,side,model.steering);
                paintWheel(g,left+scale*RIGHT_WHEEL_X,y,side,model.steering);
                foreground=paintSkinLayer(g,model,foreground,skin.get_foregroundImage(),skin.get_foregroundColor(),alpha,false);
            } catch (RuntimeException e) {
                failed=true;
            } catch (LinkageError e) {
                failed=true;
            }
        }

        private ScaleImageDrawable paintSkinLayer(Graphics3D g,Drivetrain model,ScaleImageDrawable drawable,
                Image image,Color color,float alpha,boolean bezelOnly) {
            try {
                drawable=updateScaleImageDrawable(g,model,drawable,image,model.get_width(),model.get_height(),true);
            } catch (IOException missing) {
                return drawable;
            }
            if (drawable!=null) {
                if (bezelOnly) {
                    for (int layer=0; layer<2; layer++) {
                        BufferImage source=drawable.getImage(layer);
                        BufferImage rim=rimLayer(layer,source);
                        if (rim!=source) drawable.setImage(layer,rim);
                    }
                    if (drawable.getImage(0)==null) return drawable;
                }
                drawable.setColor((color==null ? Color.WHITE : color).getCurrentColor());
                drawable.setAlpha(alpha);
                drawable.draw();
            }
            return drawable;
        }

        private void paintWheel(Graphics3D g,float x,float y,int side,float steering) {
            g.pushMatrix(Graphics3D.MATRIX_VIEW);
            try {
                g.translateMatrix(Graphics3D.MATRIX_VIEW,x,y,0);
                g.rotateMatrix(Graphics3D.MATRIX_VIEW,steering,0,0,1);
                frontWheel.draw(-side*0.5f,-side*0.5f);
            } finally { g.popMatrix(Graphics3D.MATRIX_VIEW); }
        }

        public void deInit() {
            disposeDrawable(background);
            disposeDrawable(foreground);
            disposeDrawable(body);
            disposeDrawable(frontWheel);
            background=null;
            foreground=null;
            body=null;
            frontWheel=null;
            failed=false;
            super.deInit();
        }
    }
}
