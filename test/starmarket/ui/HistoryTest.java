package starmarket.ui;

import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.*;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.Function;

/** Verify chart bounds and pointer mapping without a graphics context. */
public final class HistoryTest {
    private static <T> T proxy(Class<T> type,Function<String,Object> call) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},
                (object,method,args)->call.apply(method.getName())));
    }
    public static void verify() {
        long[] values={-1200,-3000,-2000};
        History chart=new History(values.length,i->values[i],"cr");
        if (chart.high!=-1200 || chart.low!=-3000 || chart.points[1]!=0 || chart.points[2]!=1)
            throw new AssertionError("all-negative return bounds");
        boolean[] inside={true};
        chart.positionChanged(proxy(PositionAPI.class,name->switch(name) {
            case "getWidth" -> 106f;
            case "getX" -> 100f;
            case "containsEvent" -> inside[0];
            default -> throw new AssertionError(name);
        }));
        chart.readout=proxy(LabelAPI.class,name->null);
        int[] x={103};
        var event=proxy(InputEventAPI.class,name->switch(name) {
            case "isMouseMoveEvent" -> true;
            case "getX" -> x[0];
            default -> throw new AssertionError(name);
        });
        chart.processInput(List.of(event));
        if (!chart.caption().contains("-20.00")) throw new AssertionError("oldest close");
        x[0]=153;
        chart.processInput(List.of(event));
        if (!chart.caption().contains("-30.00")) throw new AssertionError("midpoint");
        inside[0]=false;
        chart.processInput(List.of(event));
        if (!chart.caption().contains("-12.00")) throw new AssertionError("return to latest close");
        if (new History(90,i->100,"pts").points[0]!=.5f) throw new AssertionError("flat level");
    }
}
