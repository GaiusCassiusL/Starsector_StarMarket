package starmarket;

import com.fs.starfarer.api.*;
import com.fs.starfarer.api.campaign.*;
import com.fs.starfarer.api.campaign.econ.*;
import com.fs.starfarer.api.combat.StatBonus;
import com.fs.starfarer.api.ui.*;
import com.fs.starfarer.api.util.MutableValue;
import java.awt.Color;
import java.lang.reflect.Proxy;
import java.util.*;
import starmarket.model.*;
import starmarket.ui.ExchangeIntel;
import static starmarket.LocalListingsTest.api;
import static starmarket.Tests.*;
import static starmarket.model.Book.*;
import static starmarket.model.Exchange.*;

/** Exercise the game-facing market reader and Intel controls without loading a campaign. */
final class IntelTest extends Campaign.Host {
    private long today;
    private final MutableValue cash=new MutableValue(1000000);
    private Campaign run;
    private String failure="";
    long day() { return today; }
    long dayKey() { return today; }
    boolean inCampaign() { return true; }
    boolean paused() { return false; }
    MutableValue balance() { return cash; }
    void save(Book b) {}
    void notifyPayment(long amount) {}

    private String name(String field,String text) {
        if (failure.equals(field)) throw new IllegalStateException("Unavailable "+field+" name");
        return text;
    }
    private void install(Spec s) {
        // Some game types read settings when first initialized.
        Global.setSettings(api(SettingsAPI.class,m->switch(m) {
            case "getBoolean" -> false;
            case "getColor" -> Color.gray;
            case "getString" -> "Example";
            case "getFloat" -> 1f;
            case "getInt" -> 1;
            case "getCommoditySpec" -> api(CommoditySpecAPI.class,key->name("commodity","Heavy Armaments"));
            default -> null;
        }));
        var faction=api(FactionAPI.class,m->switch(m) {
            case "getDisplayName" -> name("faction","Hegemony");
            case "isHostileTo" -> false;
            default -> Color.gray;
        });
        var industry=LocalListingsTest.industry(s.industry,false,LocalListingsTest.output(s.commodity,s.size));
        var data=api(CommodityOnMarketAPI.class,m->s.size);
        var access=new StatBonus();
        access.modifyFlat("fixture",.75f);
        var market=api(MarketAPI.class,m->switch(m) {
            case "getName" -> name("market","Chicomoztoc");
            case "isInEconomy","isPlayerOwned" -> true;
            case "isHidden" -> false;
            case "getSize" -> s.size;
            case "getStabilityValue" -> 7f;
            case "getAccessibilityMod" -> access;
            case "getFactionId" -> s.faction;
            case "getFaction" -> faction;
            case "getIndustry" -> industry;
            case "getCommodityData" -> data;
            default -> throw new AssertionError(m);
        });
        var economy=api(EconomyAPI.class,m->market);
        Global.setSector(api(SectorAPI.class,m->switch(m) {
            case "getTransientScripts" -> List.of(run);
            case "getEconomy" -> economy;
            case "getPlayerFaction","getFaction" -> faction;
            default -> null;
        }));
    }

    private void advance(int days) {
        today+=days;
        for (int i=0;i<50 && !run.ready();i++) run.advance(.1f);
        check(run.ready(),"Intel fixture settled");
    }
    private void labels(Config cfg) {
        for (String field:List.of("","faction","commodity","market")) {
            failure=field;
            Book b=start();
            today=b.day;
            b.stocks.keySet().retainAll(Set.of("smd"));
            b.stocks.get("smd").held=100;
            run=new Campaign(cfg,b,this);
            try {
                advance(31);
                Company c=run.book().stocks.get("smd");
                check(c.trading() && c.statementDays==31 && c.dividends==6711,
                        "display name failure cannot affect SMD settlement: "+field);
                Signal signal=run.book().observations.get("smd");
                check(signal.commodityName.equals(field.equals("commodity") ? "hand weapons" : "Heavy Armaments"),
                        "each name lookup has its own fallback");
            } finally { run.dispose(); }
        }
        failure="";
    }

    private void controls(Config cfg) {
        Book b=start();
        today=b.day;
        b.stocks.clear();
        charter(b,"haven","Haven","player",8,CHARTER_COST);
        run=new Campaign(cfg,b,this);
        try {
            var intel=new ExchangeIntel();
            var ui=api(IntelUIAPI.class,m->null);
            intel.buttonPressConfirmed("projects",ui);
            intel.buttonPressConfirmed("pick:charter_haven",ui);
            Set<Object> buttons=new HashSet<>();
            var label=api(LabelAPI.class,m->null);
            var pos=api(PositionAPI.class,m->null);
            var button=api(ButtonAPI.class,m->m.equals("getPosition") ? pos : null);
            var tip=(TooltipMakerAPI)Proxy.newProxyInstance(TooltipMakerAPI.class.getClassLoader(),
                    new Class<?>[]{TooltipMakerAPI.class},(p,m,args)->switch(m.getName()) {
                case "addButton" -> { buttons.add(args[1]); yield button; }
                case "addPara" -> label;
                case "addSpacer" -> button;
                default -> null;
            });
            var panel=api(CustomPanelAPI.class,m->switch(m) {
                case "createUIElement" -> tip;
                case "addUIElement" -> pos;
                default -> null;
            });
            var orders=Set.of("buy","sell","maxbuy","maxsell","qty:1","delta:1");
            for (String stage:List.of("private","eligible","pending","public")) {
                buttons.clear();
                intel.createLargeDescription(panel,400,800);
                check(stage.equals("public") ? buttons.containsAll(orders) : Collections.disjoint(buttons,orders),
                        "order controls for "+stage+" charter");
                check(buttons.contains("vote:1") && buttons.contains("ipo")==stage.equals("eligible"),
                        "board and public offering controls for "+stage+" charter");
                switch (stage) {
                    case "private" -> advance(1);
                    case "eligible" -> run.command(run.book().revision,
                            draft->Simulation.openOffer(draft,draft.stocks.get("charter_haven"),true));
                    case "pending" -> advance(20);
                }
            }
        } finally { run.dispose(); }
    }

    static void verify() throws Exception {
        var settings=Global.getSettings();
        var sector=Global.getSector();
        try {
            IntelTest fixture=new IntelTest();
            Config cfg=load();
            cfg.rules.background=false;
            fixture.install(cfg.definitions.get("smd"));
            fixture.labels(cfg);
            fixture.controls(cfg);
        } finally {
            Global.setSector(sector);
            Global.setSettings(settings);
        }
    }
}
