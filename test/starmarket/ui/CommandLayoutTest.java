package starmarket.ui;

import ashlib.data.plugins.coreui.CommandTabListener;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import java.lang.reflect.Proxy;
import java.util.*;

public final class CommandLayoutTest {
    private static <T> T stub(Class<T> type,java.util.function.Function<String,Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
                (p,m,args)->answer.apply(m.getName())));
    }
    private static ButtonAPI button(float x,float width) {
        var pos=stub(PositionAPI.class,m->m.equals("getX") ? x : width);
        return stub(ButtonAPI.class,m->pos);
    }
    public static boolean placement() {
        var buttons=new HashMap<String,ButtonAPI>();
        buttons.put("income",button(141,130));
        buttons.put("custom production",button(478,205));
        var tabs=new ArrayList<CommandTabListener>();
        if (!ExchangeCommandTab.rightmost(tabs,buttons::get).equals("custom production")) return false;
        buttons.remove("custom production");
        // Listener registration order differs from the physical layout.
        for (String name:List.of("Economy","Terraforming","Faction","Research & Production","Domain",
                "Military & Templates","Absent"))
            tabs.add(stub(CommandTabListener.class,m->name));
        buttons.put("Domain",button(10,130));
        buttons.put("Faction",button(272,130));
        buttons.put("Military & Templates",button(403,205));
        buttons.put("Research & Production",button(609,240));
        buttons.put("Terraforming",button(850,170));
        buttons.put("Economy",button(1021,150));
        tabs.add(new ExchangeCommandTab());
        if (!ExchangeCommandTab.rightmost(tabs,buttons::get).equals("Economy")) return false;
        var offsets=new ArrayList<Float>();
        var pos=(PositionAPI)Proxy.newProxyInstance(PositionAPI.class.getClassLoader(),
                new Class<?>[]{PositionAPI.class},(p,m,args)->switch(m.getName()) {
            case "getX" -> 1172f;
            case "getWidth" -> 102f;
            case "inTL" -> { offsets.add((float)args[0]); offsets.add((float)args[1]); yield p; }
            default -> throw new AssertionError(m);
        });
        ExchangeCommandTab.placeButton(pos,1920,1080);
        if (!offsets.isEmpty()) return false;
        ExchangeCommandTab.placeButton(pos,1280,720);
        return offsets.size()==2 && offsets.get(0)>912 && offsets.get(0)+102<1075
                && offsets.get(1)>685 && offsets.get(1)+20<720;
    }
}
