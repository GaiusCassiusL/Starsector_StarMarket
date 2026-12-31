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
    private int saves;
    long day() { return today; }
    long dayKey() { return today; }
    boolean inCampaign() { return true; }
    boolean paused() { return false; }
    MutableValue balance() { return cash; }
    void save(Book b) { saves++; }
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
            case "getId" -> failure.equals("replaced") ? "another_colony" : "haven";
            case "getName" -> name("market","Chicomoztoc");
            case "isInEconomy" -> {
                if (failure.equals("offline")) throw new IllegalStateException("Market data unavailable");
                yield !failure.equals("removed");
            }
            case "isPlayerOwned" -> !failure.equals("lost");
            case "isHidden" -> failure.equals("hidden");
            case "getSize" -> s.size;
            case "getStabilityValue" -> 7f;
            case "getAccessibilityMod" -> access;
            case "getFactionId" -> s.faction;
            case "getFaction" -> faction;
            case "getIndustry" -> industry;
            case "getCommodityData" -> {
                if (failure.equals("broken")) throw new IllegalStateException("Market read failed");
                yield failure.equals("no supplies") ? null : data;
            }
            default -> throw new AssertionError(m);
        });
        var broken=api(MarketAPI.class,m->{ throw new IllegalStateException("Market data unavailable"); });
        var economy=api(EconomyAPI.class,m->switch(m) {
            case "getMarketsCopy" -> {
                if (failure.equals("list")) throw new IllegalStateException("Economy unavailable");
                yield failure.equals("mixed") ? List.of(broken,market) : List.of(market);
            }
            case "getMarket" -> {
                if (failure.equals("lookup")) throw new IllegalStateException("Market lookup failed");
                yield failure.equals("deleted") ? null : market;
            }
            default -> throw new AssertionError(m);
        });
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

    private void incorporate(ExchangeIntel intel,IntelUIAPI ui,CustomPanelAPI panel,Set<Object> buttons,List<String> text) {
        Book initial=run.book();
        long balance=run.fleet()+initial.wallet;
        int written=saves;
        // The campaign must protect the debit even if ownership changes after the UI checks.
        failure="lost";
        rejects(()->run.command(initial.revision,
                draft->charter(draft,"haven","Haven","player",8,run.fleet())));
        check(run.book()==initial && saves==written && run.fleet()+initial.wallet==balance,
                "lost colony cannot receive charter funds");
        intel.buttonPressConfirmed("charters",ui);
        for (String fault:List.of("list","offline","mixed")) {
            failure=fault;
            buttons.clear();
            intel.createLargeDescription(panel,400,800);
            check(buttons.contains("refresh") && buttons.contains("found:haven")==fault.equals("mixed"),
                    "unavailable market cannot block other colonies: "+fault);
        }
        for (String fault:List.of("offline","lookup")) {
            failure="";
            intel.buttonPressConfirmed("found:haven",ui);
            failure=fault;
            buttons.clear();
            intel.createLargeDescription(panel,400,800);
            check(!buttons.contains("confirm") && buttons.contains("refresh"),"preview cancelled on "+fault);
            failure="";
            intel.buttonPressConfirmed("confirm",ui);
            check(run.book()==initial && saves==written && run.fleet()+initial.wallet==balance,
                    "cancelled preview stays invalid after recovery");
        }
        for (String fault:List.of("removed","deleted","hidden","lost","replaced","no supplies","broken","offline","lookup","market")) {
            failure="market";
            buttons.clear();
            text.clear();
            intel.createLargeDescription(panel,400,800);
            check(buttons.contains("found:haven") && text.contains("Incorporate at haven"),"colony name fallback");
            intel.buttonPressConfirmed("found:haven",ui);
            intel.createLargeDescription(panel,400,800);
            check(buttons.contains("confirm") && text.stream().anyMatch(t->t.endsWith(" at haven?")),
                    "preview uses the same colony name");
            failure=fault;
            intel.buttonPressConfirmed("confirm",ui);
            if (fault.equals("market")) break;
            check(run.ready() && run.book()==initial && saves==written && run.fleet()+initial.wallet==balance &&
                    !initial.stocks.containsKey("charter_haven") && initial.ledger.isEmpty(),
                    "invalid colony at confirmation changes nothing: "+fault);
        }
        Company founded=run.book().stocks.get("charter_haven");
        check(founded!=null && !founded.suspended() && founded.spec.name.equals("haven Colonial Freight") &&
                run.fleet()+run.book().wallet==balance-CHARTER_COST && saves==written+1,
                "successful retry incorporates exactly once despite missing label");
        failure="";
    }

    private void controls(Config cfg) {
        Book b=start();
        today=b.day;
        b.stocks.keySet().retainAll(Set.of("smd"));
        run=new Campaign(cfg,b,this);
        try {
            var intel=new ExchangeIntel();
            var ui=api(IntelUIAPI.class,m->null);
            Set<Object> buttons=new HashSet<>();
            List<String> text=new ArrayList<>();
            var label=api(LabelAPI.class,m->null);
            var pos=api(PositionAPI.class,m->null);
            var button=api(ButtonAPI.class,m->m.equals("getPosition") ? pos : null);
            var tip=(TooltipMakerAPI)Proxy.newProxyInstance(TooltipMakerAPI.class.getClassLoader(),
                    new Class<?>[]{TooltipMakerAPI.class},(p,m,args)->switch(m.getName()) {
                case "addButton" -> { buttons.add(args[1]); text.add((String)args[0]); yield button; }
                case "addPara" -> { text.add((String)args[0]); yield label; }
                case "addSpacer" -> button;
                default -> null;
            });
            var panel=api(CustomPanelAPI.class,m->switch(m) {
                case "createUIElement" -> tip;
                case "addUIElement" -> pos;
                default -> null;
            });
            incorporate(intel,ui,panel,buttons,text);
            intel.buttonPressConfirmed("projects",ui);
            intel.buttonPressConfirmed("pick:charter_haven",ui);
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
