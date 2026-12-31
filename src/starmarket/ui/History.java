package starmarket.ui;

import com.fs.starfarer.api.campaign.BaseCustomUIPanelPlugin;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import java.util.List;
import java.util.function.IntToLongFunction;
import static starmarket.model.Exchange.money;
import static org.lwjgl.opengl.GL11.*;

/** Geometry is prepared once. Hover updates the value only when the selected close changes. */
final class History extends BaseCustomUIPanelPlugin {
    final float[] points;
    long low = Long.MAX_VALUE, high = Long.MIN_VALUE;
    private PositionAPI pos;
    private final long[] values;
    private final String unit;
    private int hover=-1;
    LabelAPI readout;

    History(int count,IntToLongFunction source,String unit) {
        this.unit=unit;
        points = new float[count];
        values = new long[count];
        for (int i=0;i<count;i++) {
            values[i]=source.applyAsLong(count-i-1);
            low = Math.min(low,values[i]);
            high = Math.max(high,values[i]);
        }
        for (int i=0;i<count;i++)
            points[i] = low == high ? .5f : (float)(values[i]-low)/(high-low);
    }
    String caption() {
        int ago=hover<0 ? 0 : points.length-1-hover;
        return (ago==0 ? "Latest" : ago+(ago==1 ? " close ago" : " closes ago"))+
                "    "+money(values[points.length-1-ago])+" "+unit;
    }
    public void processInput(List<InputEventAPI> events) {
        if (pos==null || readout==null || pos.getWidth()<=6) return;
        for (InputEventAPI e:events) if (e.isMouseMoveEvent()) {
            int selected=pos.containsEvent(e) ? Math.max(0,Math.min(points.length-1,
                    Math.round((e.getX()-pos.getX()-3)*(points.length-1)/(pos.getWidth()-6)))) : -1;
            if (selected!=hover) {
                hover=selected;
                readout.setText(caption());
            }
        }
    }
    public void positionChanged(PositionAPI p) { pos = p; }
    public void render(float alpha) {
        if (pos == null || points.length < 2) return;
        float x=pos.getX()+3, y=pos.getY()+4, w=pos.getWidth()-6, h=pos.getHeight()-8;
        glPushAttrib(GL_ENABLE_BIT | GL_CURRENT_BIT | GL_COLOR_BUFFER_BIT | GL_LINE_BIT);
        try {
            glDisable(GL_TEXTURE_2D);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glLineWidth(1);
            glColor4f(.4f,.75f,1,.25f*alpha);
            glBegin(GL_LINES);
            for (int i=0;i<=4;i++) {
                glVertex2f(x,y+i*h/4); glVertex2f(x+w,y+i*h/4);
            }
            glEnd();
            glLineWidth(2);
            if (points[points.length-1] >= points[0]) glColor4f(.35f,1,.79f,alpha);
            else glColor4f(1,.5f,.36f,alpha);
            glBegin(GL_LINE_STRIP);
            for (int i=0;i<points.length;i++) glVertex2f(x+i*w/(points.length-1),y+h*points[i]);
            glEnd();
            if (hover>=0) {
                float px=x+hover*w/(points.length-1),py=y+h*points[hover];
                glColor4f(1,.84f,.37f,alpha);
                glLineWidth(1);
                glBegin(GL_LINES);
                glVertex2f(px,y); glVertex2f(px,y+h);
                glVertex2f(px-4,py); glVertex2f(px+4,py);
                glEnd();
            }
        } finally { glPopAttrib(); }
    }
}
