package starmarket;

import ashlib.data.plugins.coreui.*;
import com.fs.starfarer.api.*;
import com.fs.starfarer.api.campaign.*;
import com.fs.starfarer.api.campaign.comm.*;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.listeners.ListenerManagerAPI;
import com.fs.starfarer.api.ui.*;
import com.fs.starfarer.api.util.MutableValue;
import java.awt.Color;
import java.lang.reflect.Proxy;
import java.util.*;
import starmarket.model.Book;
import starmarket.ui.ExchangeIntel;
import static starmarket.LocalListingsTest.api;
import static starmarket.Tests.*;

/** Real AshLib panel lifecycle with simulated game services and native action payloads. */
final class CommandTest extends Campaign.Host {
    private final Book initial=start();
    private final MutableValue credits=new MutableValue(100000);
    private final List<IntelInfoPlugin> entries=new ArrayList<>();
    private final List<CommandTabListener> tabs=new ArrayList<>();
    private final Set<Object> buttons=new HashSet<>();
    private TooltipMakerAPI.ActionListenerDelegate listener;
    private Campaign run;
    private boolean ash;
    private int draws, saves;
    long day() { return initial.day; }
    MutableValue balance() { return credits; }
    void save(Book b) { saves++; }
    Book.Signal read(Book.Spec spec,Map<String,MarketAPI> markets) { return new Book.Signal(); }

    private CustomPanelAPI panel() {
        var pos=api(PositionAPI.class,m->switch(m) {
            case "getWidth" -> 1260f;
            case "getHeight" -> 715f;
            default -> null;
        });
        var label=api(LabelAPI.class,m->null);
        var button=api(ButtonAPI.class,m->m.equals("getPosition") ? pos : null);
        var field=api(TextFieldAPI.class,m->m.equals("getText") ? "" : null);
        var tip=(TooltipMakerAPI)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{TooltipMakerAPI.class},(p,m,args)->switch(m.getName()) {
            case "setActionListenerDelegate" -> { listener=(TooltipMakerAPI.ActionListenerDelegate)args[0]; yield null; }
            case "addButton" -> { buttons.add(args[1]); yield button; }
            case "addPara" -> label;
            case "addTextField" -> field;
            case "addSpacer" -> button;
            default -> null;
        });
        return (CustomPanelAPI)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{CustomPanelAPI.class},(p,m,args)->switch(m.getName()) {
            case "getPosition","addUIElement" -> pos;
            case "createUIElement" -> {
                if ((float)args[1]>660) throw new AssertionError("Command content covers navigation");
                yield tip;
            }
            case "clearChildren" -> { draws++; buttons.clear(); listener=null; yield null; }
            default -> null;
        });
    }
    private SectorAPI services() {
        var mods=api(ModManagerAPI.class,m->ash);
        Global.setSettings(api(SettingsAPI.class,m->switch(m) {
            case "getBoolean" -> false;
            case "getColor" -> Color.gray;
            case "getString" -> "Example";
            case "getFloat" -> 1f;
            case "getInt" -> 1;
            case "getScreenHeight" -> 720f;
            case "getModManager" -> mods;
            case "createCustom" -> panel();
            default -> null;
        }));
        var intel=(IntelManagerAPI)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{IntelManagerAPI.class},(p,m,args)->switch(m.getName()) {
            case "hasIntelOfClass" -> !entries.isEmpty();
            case "getIntel" -> entries;
            case "addIntel" -> entries.add((IntelInfoPlugin)args[0]);
            case "removeIntel" -> entries.remove(args[0]);
            default -> throw new AssertionError(m);
        });
        var registry=(ListenerManagerAPI)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ListenerManagerAPI.class},(p,m,args)->switch(m.getName()) {
            case "addListener" -> {
                check(Boolean.TRUE.equals(args[1]),"Command listener stays out of saves");
                yield tabs.add((CommandTabListener)args[0]);
            }
            case "removeListenerOfClass" -> tabs.removeIf(((Class<?>)args[0])::isInstance);
            default -> throw new AssertionError(m);
        });
        var faction=api(FactionAPI.class,m->Color.gray);
        return api(SectorAPI.class,m->switch(m) {
            case "getIntelManager" -> intel;
            case "getListenerManager" -> registry;
            case "getTransientScripts" -> List.of(run);
            case "getPlayerFaction","getFaction" -> faction;
            default -> null;
        });
    }
    private void click(CommandUIPlugin panel,String id) {
        check(buttons.contains(id),"Command button "+id);
        listener.actionPerformed(null,api(ButtonAPI.class,m->m.equals("getCustomData") ? id : null));
        panel.advance(.01f);
    }
    private void exercise() {
        var sector=services();
        Global.setSector(sector);
        run=new Campaign(config,initial,this);
        check(!StarMarketPlugin.installUI(sector,true) && entries.size()==1,"Intel fallback without AshLib");
        ash=true;
        check(!StarMarketPlugin.installUI(sector,false) && entries.size()==1,"Intel override");
        StarMarketPlugin.installUI(sector,true);
        check(StarMarketPlugin.installUI(sector,true) && tabs.size()==1 && entries.isEmpty(),
                "replace existing Intel, one transient Command tab");
        CommandTabListener tab=tabs.get(0);
        check(tab.getNameForTab().equals("Exchange") && tab.getButtonToReplace()==null,"additional Command tab");
        tab.performRecalculations(panel());
        CommandUIPlugin panel=tab.createPlugin();
        panel.init(null,null,null);
        check(draws==0,"opening Command leaves Exchange unbuilt");
        for (int i=0;i<100;i++) panel.advance(.01f);
        check(draws==1 && listener!=null,"unchanged panel built once");
        listener.actionPerformed(new IntelInfoPlugin.TableRowClickData("pick:apc",null),null);
        panel.advance(.01f);
        click(panel,"buy");
        check(buttons.contains("confirm"),"table row opens real order ticket");
        tab.performRefresh(api(ButtonAPI.class,m->"Colonies"));
        panel.advance(.01f);
        check(!buttons.contains("confirm") && saves==0 && credits.get()==100000,"tab switch cancels preview");
        click(panel,"qty:10");
        click(panel,"buy");
        panel.buttonPressed("confirm");
        panel.buttonPressed("confirm");
        panel.advance(.01f);
        check(saves==1 && run.book().stocks.get("apc").held==10 && run.fleet()+run.book().wallet==9899248,
                "one confirmed order on shared account");
        click(panel,"portfolio");
        check(buttons.contains("plotValue"),"portfolio reachable");
        panel.clearUI(true);
        tabs.clear(); // The game drops transient listeners when loading a new session.
        ash=false;
        check(!StarMarketPlugin.installUI(sector,true) && entries.size()==1 &&
                entries.get(0) instanceof ExchangeIntel && run.book().stocks.get("apc").held==10,
                "return to Intel without changing positions");
    }
    static void verify() {
        check(starmarket.ui.CommandLayoutTest.placement(),"append after vanilla and modded Command tabs");
        var settings=Global.getSettings();
        var sector=Global.getSector();
        var test=new CommandTest();
        try { test.exercise(); }
        finally {
            if (test.run!=null) test.run.dispose();
            Global.setSector(sector);
            Global.setSettings(settings);
        }
    }
}
