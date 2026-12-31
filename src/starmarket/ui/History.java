package starmarket.ui;

import com.fs.starfarer.api.campaign.BaseCustomUIPanelPlugin;
import com.fs.starfarer.api.ui.PositionAPI;
import starmarket.model.Book.Company;
import static org.lwjgl.opengl.GL11.*;

/** Tiny price strip. All geometry is prepared once when the company is selected. */
final class History extends BaseCustomUIPanelPlugin {
    final float[] points;
    long low = Long.MAX_VALUE, high;
    private PositionAPI pos;

    History(Company c) {
        points = new float[c.count];
        for (int i=0;i<c.count;i++) {
            low = Math.min(low,c.close(i));
            high = Math.max(high,c.close(i));
        }
        for (int i=0;i<c.count;i++)
            points[i] = low == high ? .5f : (float)(c.close(c.count-1-i)-low)/(high-low);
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
        } finally { glPopAttrib(); }
    }
}
