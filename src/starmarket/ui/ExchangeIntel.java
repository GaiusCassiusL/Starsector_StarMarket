package starmarket.ui;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.ui.*;
import com.fs.starfarer.api.util.Misc;
import java.awt.Color;
import java.util.*;
import starmarket.Campaign;
import starmarket.model.*;
import starmarket.model.MarketData.Filter;
import starmarket.model.MarketData.Sort;
import java.util.function.IntToLongFunction;
import static starmarket.model.Book.*;
import static starmarket.model.Exchange.*;

public final class ExchangeIntel extends BaseIntelPlugin {
    // UI-only state. Reopening a save never restores a live confirmation.
    private transient String page, selected, message, proposed;
    private transient int amount, listingPage, projectPage;
    private static final int PAGE_SIZE=8;
    private transient long version, previewVersion;
    private transient Ticket ticket;
    private transient boolean error;
    private transient String query, industry, indexKey;
    private transient Filter filter;
    private transient Sort sort;
    private transient int span;
    private transient boolean descending, plotHoldings;
    private transient TextFieldAPI searchBox, targetBox;
    private transient List<Company> rows;
    private transient TooltipMakerAPI.ActionListenerDelegate actions;

    protected String getName() { return "Sector Exchange"; }
    public String getIcon() { return "graphics/icons/intel/tradefleet_valuable.png"; }
    public boolean hasSmallDescription() { return false; }
    public boolean hasLargeDescription() { return true; }
    @Override public void notifyPlayerAboutToOpenIntelScreen() {
        super.notifyPlayerAboutToOpenIntelScreen();
        cancelPreview();
    }
    void cancelPreview() {
        proposed = message = null;
        ticket = null;
        error = false;
    }
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = super.getIntelTags(map);
        tags.add(Tags.INTEL_TRADE);
        return tags;
    }
    protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode) {
        info.addPara("Shares, dividends and charters", Misc.getBasePlayerColor(),3);
    }
    private static Color change(long value) {
        return value < 0 ? Misc.getNegativeHighlightColor() :
                value > 0 ? Misc.getPositiveHighlightColor() : Misc.getTextColor();
    }
    private static String move(Company c) {
        if (c.suspended()) return "HALT";
        if (!c.trading()) return "Private";
        if (!c.hasMove()) return "--";
        double d = 100d*(c.quote-c.previous)/c.previous;
        return (d>0?"+":"") + percent(d);
    }
    private static Color moveColor(Company c) {
        return change(c.hasMove() ? c.quote-c.previous : 0);
    }

    public void createLargeDescription(CustomPanelAPI panel, float width, float height) {
        renderExchange(panel,width,height,null);
    }
    void renderExchange(CustomPanelAPI panel,float width,float height,TooltipMakerAPI.ActionListenerDelegate listener) {
        actions=listener;
        Campaign run = Campaign.current();
        if (run == null) {
            TooltipMakerAPI empty = panel.createUIElement(width,height,true);
            empty.addPara("Waiting for the campaign to load.",5);
            panel.addUIElement(empty).inTL(0,0);
            return;
        }
        Book b = run.book();
        if (filter==null) {
            filter=Filter.ALL;
            sort=Sort.LISTED;
            query=industry=indexKey="";
            span=30;
        }
        searchBox=targetBox=null;
        version = b.revision;
        if (amount < 1) amount = 100;
        if (page == null) page = "board";
        // The sidebar keeps the board's search and ordering when a company is opened.
        // Projects use the full roster so a filter cannot hide a rights offer.
        rows="projects".equals(page) ? new ArrayList<>(b.stocks.values())
                : MarketData.screen(b,query,filter,industry,sort,descending);
        setRowPage(Math.max(0,Math.min(rowPage(),(rows.size()-1)/PAGE_SIZE)));
        if (!b.stocks.containsKey(selected)) selected = b.stocks.keySet().iterator().next();
        Company c = b.stocks.get(selected);
        float sidebar = width >= 510 ? Math.min(232,Math.max(174,width*.29f)) : 0;
        if (sidebar > 0) {
            View nav = new View(panel,0,sidebar,height);
            navigation(nav,run);
            nav.finish();
        }
        boolean split = "company".equals(page) && proposed == null && width-sidebar >= 740;
        float left = split ? Math.min(455,(width-sidebar)*.48f) : width-sidebar;
        View v = new View(panel,sidebar,left,height);
        if (sidebar == 0) {
            v.pair("Exchange","board","Portfolio","portfolio");
            v.pair("Indices","indices","Watchlist","watch");
            v.pair("News","news","Ledger","ledger");
            v.pair("Projects","projects","Charters","charters");
            v.button("Local listings","locals");
        }
        if (message != null) v.t.addPara(message,error ? change(-1) : Misc.getHighlightColor(),5);
        if (!run.ready()) {
            v.t.addPara(run.status(),change(-1),5);
            v.button("Refresh","refresh");
        }
        if (proposed != null && previewVersion != version) {
            proposed=null;
            ticket=null;
            v.t.addPara("The market has moved. Review your order again.",change(-1),5);
        }
        if (proposed != null) {
            try { confirm(v,run,c); }
            catch (IllegalArgumentException stale) {
                proposed=null;
                ticket=null;
                v.t.addPara(stale.getMessage(),change(-1),5);
                v.button("Refresh","refresh");
            }
        }
        else switch (page) {
            case "indices" -> indices(v,b);
            case "watch" -> watchlist(v,b);
            case "research" -> research(v,c,b);
            case "portfolio" -> portfolio(v,b,run.rules);
            case "news" -> journal(v,"Sector wire",b.news);
            case "ledger" -> journal(v,"Account activity",b.ledger);
            case "company" -> {
                company(v,run,c);
                if (split) {
                    View finances = new View(panel,sidebar+left,width-sidebar-left,height);
                    finances.title("Company report");
                    accounts(finances,run,c);
                    finances.finish();
                } else accounts(v,run,c);
            }
            case "projects" -> projects(v,b);
            case "locals" -> locals(v,run);
            case "charters" -> charters(v,b);
            default -> market(v,b);
        }
        v.finish();
    }
    private final class View {
        final CustomPanelAPI panel;
        final TooltipMakerAPI t;
        final float x,w;
        View(CustomPanelAPI p, float x, float width, float height) {
            panel=p;
            this.x=x;
            w=width-25;
            t=p.createUIElement(width-4,height-4,true);
            // Intel supplies its own listener. Command needs the delegate before creating controls.
            if (actions!=null) t.setActionListenerDelegate(actions);
            t.setButtonFontDefault();
            t.setTitleOrbitronLarge();
        }
        void finish() { panel.addUIElement(t).inTL(x,0); }
        void heading(String label) { t.addSectionHeading(label,Alignment.MID,10); }
        void title(String label) {
            t.setParaOrbitronLarge();
            t.addPara(label,Misc.getBasePlayerColor(),3);
            t.setParaFontDefault();
        }
        void line(String text) { t.addPara(text,5); }
        void field(String key,String value) { field(key,value,Misc.getHighlightColor()); }
        void field(String key,String value,Color color) {
            LabelAPI label=t.addPara(key + "     " + value,Misc.getTextColor(),6);
            label.setHighlight(value);
            label.setHighlightColor(color);
        }
        void button(String text,String id) {
            if (text.length()*10 > w) t.setButtonFontVictor14();
            boolean active = proposed==null && (id.equals(page) || ("company".equals(page) && id.equals("pick:"+selected)));
            if (active) t.addButton(text,id,Misc.getHighlightColor(),Misc.getDarkPlayerColor(),w,24,5);
            else t.addButton(text,id,w,24,5);
            t.setButtonFontDefault();
        }
        void pair(String a,String first,String b,String second) {
            if (w < 228 && (w<184 || !"prevPage".equals(first))) { button(a,first); button(b,second); return; }
            float half = (w-6)/2;
            t.addButton(a,first,half,24,5);
            t.addButton(b,second,half,24,-24).getPosition().setXAlignOffset(half+6);
            t.addSpacer(0).getPosition().setXAlignOffset(-half-6);
        }
        void periods() {
            float size=(w-12)/3;
            int i=0;
            for (int n:new int[]{7,30,90}) {
                t.addButton(Integer.toString(n),"span:"+n,n==span ? Misc.getHighlightColor() : Misc.getBasePlayerColor(),
                        Misc.getDarkPlayerColor(),size,24,i==0 ? 5 : -24).getPosition().setXAlignOffset(i==0 ? 0 : size+6);
                i++;
            }
            t.addSpacer(0).getPosition().setXAlignOffset(-2*(size+6));
        }
    }
    private void navigation(View v,Campaign run) {
        Book b = run.book();
        v.t.setTitleSmallOrbitron();
        v.t.addTitle("Sector Exchange",Misc.getBasePlayerColor());
        v.t.addPara(date(b.day) + "   /   " + (run.ready() ? "OPEN" : "HOLD"),Misc.getBasePlayerColor(),5);
        v.t.addPara(money(run.fleet()) + " cr",Misc.getHighlightColor(),4);
        v.button("Market overview","board");
        v.button("Market indices","indices");
        v.button("Watchlist & alerts","watch");
        v.button("Portfolio","portfolio");
        v.button("Account activity","ledger");
        v.button("Sector wire","news");
        v.button("Capital projects","projects");
        v.button("Colony charters","charters");
        v.button("Local listings","locals");
        boolean filtered=!"projects".equals(page) && rows.size()!=b.stocks.size();
        v.heading((filtered ? "Matches   " : "Listings   ")+range());
        if (filtered && !"board".equals(page)) v.button("Clear filters","reset");
        pageButtons(v);
        for (Company c : visible()) {
            String prefix = (c.held>0 ? "* " : "")+(c.watched ? "+ " : "");
            v.button(prefix+c.spec.ticker + "    " + (c.suspended() ? "HALT" : money(c.quote)),"pick:"+c.spec.id);
        }
        v.line("* Held    + Watched");
    }
    private int rowPage() { return "projects".equals(page) ? projectPage : listingPage; }
    private void setRowPage(int n) {
        if ("projects".equals(page)) projectPage=n;
        else listingPage=n;
    }
    private String range() {
        if (rows.isEmpty()) return "0 matches";
        int offset=rowPage()*PAGE_SIZE;
        return (offset+1)+"-"+Math.min(offset+PAGE_SIZE,rows.size())+" of "+rows.size();
    }
    private List<Company> visible() {
        int offset=rowPage()*PAGE_SIZE;
        return rows.subList(offset,Math.min(offset+PAGE_SIZE,rows.size()));
    }
    private void pageButtons(View v) {
        if (rows.size()>PAGE_SIZE) v.pair("Previous","prevPage","Next","nextPage");
    }
    private void market(View v,Book b) {
        v.title("Market overview");
        v.line("Find a ticker, company, market, commodity or faction");
        searchBox=v.t.addTextField(v.w,5);
        searchBox.setMaxChars(80);
        searchBox.setText(query);
        searchBox.setHint("Search listings");
        v.pair("Search","search","Clear all","reset");
        v.pair(filter.title,"filter",industry.isEmpty()?"All industries":MarketData.label(industry),"industry");
        v.pair("Sort by "+sort.title,"sort",descending?"Descending":"Ascending","direction");
        v.field("Listings",range());
        if (rows.isEmpty()) { v.line("No listings match. Clear the filters or try another search."); return; }
        if (sort==Sort.RISK) v.line("Volatility ranks trading stocks with at least three closes. Unranked listings appear last.");
        if (sort==Sort.MOVE) v.line("Daily change ranks trading stocks with two closes. Unranked listings appear last.");
        pageButtons(v);
        if (v.w >= 605) {
            v.t.beginTable(getFactionForUIColors(),31f,"Stock",68f,"Company",v.w*.36f,
                    "Price",78f,"Day",77f,"Operating outlook",v.w*.64f-223f);
            v.t.makeTableItemsClickable();
            for (Company c : visible()) {
                v.t.addRow(Misc.getHighlightColor(),c.spec.ticker,Alignment.LMID,Misc.getTextColor(),c.spec.name,
                        money(c.quote),moveColor(c),move(c),
                        Alignment.LMID,Misc.getBasePlayerColor(),c.suspended()?c.suspension:c.reason);
                v.t.setIdForAddedRow("pick:"+c.spec.id);
            }
            v.t.addTable("No listings",0,12);
            v.heading("Recent dispatches");
            if (b.news.isEmpty()) v.line("No corporate news yet.");
            for (int i=0;i<Math.min(5,b.news.size());i++) v.line(b.news.get(i));
            return;
        }
        for (Company c : visible()) {
            v.button(c.spec.ticker + "    " + c.spec.name,"pick:"+c.spec.id);
            v.field(money(c.quote) + " cr",move(c),moveColor(c));
            v.t.addPara(c.suspended()?c.suspension:c.reason,Misc.getBasePlayerColor(),2);
            v.t.addSpacer(4);
        }
    }
    private void locals(View v,Campaign run) {
        Book b=run.book();
        int n=run.localCount(), limit=run.listingLimit();
        v.title("Local listings");
        v.line("Generate additional companies from working industries at non-player markets. Each company tracks a commodity that its industry produces.");
        v.field("Local companies",n+" of "+limit);
        v.field("Automatic listings",run.autoListings()?"On":"Off");
        if (limit==0) v.line("Local listings are disabled in settings.");
        else if (n>=limit) v.line("The listing limit has been reached. Existing companies remain active.");
        else if (!run.listingsDue()) v.field("Next review",date(b.nextListingDay));
        else v.line("The next review can take place immediately.");
        v.line("Reviews add up to four companies every 30 days. Turning this off stops new listings and keeps existing companies and investments.");
        if (run.ready() && (run.autoListings() || limit>0))
            v.button(run.autoListings()?"Stop new listings":"Enable automatic listings","toggleLocal");
        if (n>0) v.heading("Generated companies");
        for (Company c : b.stocks.values()) if (c.spec.generated) {
            v.button(c.spec.ticker+"   "+c.spec.name,"pick:"+c.spec.id);
            v.line(c.spec.commodity.replace('_',' ')+"   /   "+(c.suspended()?"Suspended":money(c.quote)+" cr"));
        }
    }
    @Override public void tableRowClicked(IntelUIAPI ui,TableRowClickData data) {
        buttonPressConfirmed(data.rowId,ui);
    }
    private void chart(View v,int available,IntToLongFunction values,String unit) {
        if (available<2) { v.line("Waiting for a second close."); return; }
        int n=Math.min(available,span);
        History chart=new History(n,values,unit);
        v.line(n+" closes shown    /    Hover for values");
        v.periods();
        v.t.addCustom(v.panel.createCustomPanel(v.w, v.w>=500 ? 138 : 92,chart),5);
        chart.readout=v.t.addPara(chart.caption(),Misc.getHighlightColor(),4);
        v.field("Low / high",money(chart.low)+" / "+money(chart.high));
        long delta=values.applyAsLong(0)-values.applyAsLong(n-1);
        v.field("Window change",signed(delta)+" "+unit,change(delta));
    }
    private void indices(View v,Book b) {
        v.title("Market indices");
        v.line("Indices give equal weight to publicly traded stocks. They start at 1,000 and track closing prices, excluding dividends.");
        if (b.indices.isEmpty()) { v.line("Waiting for the first trading day."); return; }
        if (!b.indices.containsKey(indexKey)) indexKey=MarketData.SECTOR;
        Series selectedIndex=b.indices.get(indexKey);
        if (selectedIndex!=null) {
            v.heading(MarketData.label(indexKey)+"   /   "+selectedIndex.members+" at last close");
            chart(v,selectedIndex.count,selectedIndex::at,"pts");
            if (!indexKey.isEmpty()) v.button("Browse these companies","browseIndex");
        }
        v.heading("Closing levels   /   Daily movement");
        for (var entry:b.indices.entrySet()) {
            Series s=entry.getValue();
            long latest=s.at(0),prev=s.at(1);
            String move=(latest>prev ? "+" : "")+percent(100d*(latest-prev)/prev);
            v.button(MarketData.label(entry.getKey())+"    "+money(latest)+"    "+move,"index:"+entry.getKey());
        }
    }
    private void watchlist(View v,Book b) {
        v.title("Watchlist & alerts");
        v.line("Choose Research & alerts from a company to set a closing price target. Each alert fires once.");
        boolean empty=true;
        for (Company c:b.stocks.values()) {
            if (!c.watched && c.alertAbove==0 && c.alertBelow==0) continue;
            empty=false;
            v.button(c.spec.ticker+"   "+c.spec.name,"pick:"+c.spec.id);
            v.field(c.awaitingClose ? "Marked price" : "Close",money(c.quote)+"   "+move(c),moveColor(c));
            if (c.alertAbove>0) v.line("Upper target   "+money(c.alertAbove));
            if (c.alertBelow>0) v.line("Lower target   "+money(c.alertBelow));
        }
        if (empty) v.line("No watched companies yet. Select a listing and press Watch.");
        journal(v,"Triggered alerts",b.alerts);
    }
    private void research(View v,Company c,Book b) {
        v.title(c.spec.ticker+"   /   "+c.spec.name);
        v.pair("Company","company",c.watched?"Unwatch":"Watch","watchToggle");
        chart(v,c.historyCount(),c::close,"cr");
        v.heading("Closing price alerts");
        v.line("Enter a target in credits. Upper and lower alerts are independent. Active targets stay on the watchlist.");
        targetBox=v.t.addTextField(v.w,5);
        targetBox.setMaxChars(16);
        targetBox.setHint("Target in credits");
        v.pair("Set upper","alertHigh","Set lower","alertLow");
        if (c.alertAbove>0) v.button("Clear upper    "+money(c.alertAbove),"clearHigh");
        if (c.alertBelow>0) v.button("Clear lower    "+money(c.alertBelow),"clearLow");
        v.heading("Risk indicators");
        MarketData.Risk risk=MarketData.risk(c);
        if (risk.changes()<2) v.line("Waiting for three closes to estimate volatility.");
        else {
            v.line("Based on the last "+risk.changes()+" closing price changes.");
            v.field("Volatility",percent(risk.volatility()));
            v.field("Largest peak-to-trough fall",percent(risk.drawdown()));
            v.line("Volatility measures how much daily returns vary. The largest fall measures a decline from a previous high.");
        }
        v.field("Daily trading limit",c.spec.liquidity+" shares");
        v.field("Reserve cushion",signed(c.cash-c.reserve),change(c.cash-c.reserve));
        Signal s=b.currentSignal(c.spec.id);
        if (c.suspended()) v.t.addPara(c.suspension,change(-1),4);
        else if (s!=null) {
            if (s.disrupted) v.t.addPara("Production interrupted",change(-1),4);
            if (s.lost) v.t.addPara("Change of control",change(-1),4);
            if (s.deficit>0) v.t.addPara("Shortage of "+s.deficit+" levels",change(-1),4);
        }
        if (c.arrears>0) v.field("Unpaid losses",money(c.arrears),change(-1));
        v.heading("Annual statements");
        if (c.annualMonths>0) annual(v,"Cycle "+java.time.LocalDate.ofEpochDay(c.annualDay-1).getYear(),
                c.annualMonths,c.annualSales,c.annualCost,c.annualPool);
        else v.line("No previous cycle statement recorded.");
        annual(v,"Current cycle",c.yearMonths,c.yearSales,c.yearCost,c.yearPool);
        v.line("Only recorded monthly closes are included. New listings and upgrades can have partial years.");
        journal(v,"Company news",c.dispatches);
    }
    private static String monthlyCloses(int months) {
        return months==1 ? "1 monthly close" : months+" monthly closes";
    }
    private void annual(View v,String title,int months,long sales,long cost,long pool) {
        v.field(title,monthlyCloses(months));
        if (months==0) return;
        v.field("Sales",money(sales));
        v.field("Operating costs",money(cost));
        v.field("Profit",signed(sales-cost),change(sales-cost));
        v.field("Dividend pool",money(pool));
    }
    private void portfolio(View v, Book b, Rules r) {
        v.title("Portfolio");
        long cost=0,value=0,real=0,div=0,escrow=0;
        for (Company c : b.stocks.values()) {
            cost += c.cost; value += c.held*bid(c,r); real += c.realized;
            div += c.dividends; escrow += c.escrow();
        }
        v.field("Invested cost",money(cost));
        v.field("Marked at bid",money(value));
        v.field("Open gain / loss",signed(value-cost),change(value-cost));
        v.field("Realized",signed(real),change(real));
        v.field("Dividends",money(div));
        v.field("Total return",signed(real+div+value-cost),change(real+div+value-cost));
        v.field("Project escrow",money(escrow));
        v.field("Exchange change",money(b.wallet));
        v.heading("Portfolio history");
        v.pair("Total return","plotReturn","Holdings value","plotValue");
        Series series=plotHoldings ? b.holdings : b.performance;
        v.line(plotHoldings ? "Daily value of shares at bid. Purchases and sales change this line." :
                "Daily realized and open gains plus dividends, in credits. Cash contributions are excluded.");
        chart(v,series.count,series::at,"cr");
        v.line("Suspended positions use the last bid adjusted for dividends. Marks exclude exit fees. Unsettled change counts toward your next order.");
        v.heading("Holdings");
        if (cost==0) v.line("No shares held. Choose a listing to review a trade.");
        for (Company c : b.stocks.values()) if (c.held>0) {
            v.button(c.spec.ticker + "   " + c.held + " shares    " + percent(c.stake()),"pick:"+c.spec.id);
            v.field("Average cost",money(Math.round((double)c.cost/c.held)));
            v.field("At bid",money(c.held*bid(c,r)));
            v.field("Open result",signed(paper(c,r)),change(paper(c,r)));
            int sellable=Math.min(c.saleLimit(),c.volume());
            if (sellable>0 && !c.suspended()) {
                Ticket sale=quote(c,r,false,sellable);
                v.field("Exit fee for "+sellable+" shares",money(sale.fee()));
                v.field("Net for that sale",money(sale.transfer()));
            }
        }
    }
    private void journal(View v,String heading,List<String> events) {
        v.title(heading);
        if (events.isEmpty()) v.line("No activity recorded yet.");
        for (String s : events) v.t.addPara(s,9);
    }
    private void company(View v,Campaign run,Company c) {
        Rules r = run.rules;
        v.title(c.spec.ticker + "   /   " + money(c.quote) + " cr");
        v.t.addPara(c.spec.name + "    " + move(c),moveColor(c),5);
        v.pair("Research & alerts","research",c.watched?"Unwatch":"Watch","watchToggle");
        v.line(c.spec.description);
        v.t.addPara(c.reason,Misc.getBasePlayerColor(),5);
        Book b=run.book();
        Signal s=b.currentSignal(c.spec.id);
        if (s!=null && !s.missing) {
            v.line(s.location+"   /   Stability "+Math.round(s.stability)+"   /   Access "+percent(s.access*100));
            v.line(c.spec.commodity.replace('_',' ')+" availability "+s.supply+"   /   Deficit "+s.deficit+
                    (s.disrupted ? "   /   Disrupted" : ""));
        }
        if (c.suspended()) v.t.addPara(c.suspension,change(-1),6);
        else if (!c.trading()) {
            v.heading("Private charter");
            v.line("Your founder shares are locked until the public offering succeeds. See Investment project for details.");
        }
        else {
            v.heading("Order ticket");
            v.field("Fleet credits",money(run.fleet()));
            v.field("Shares held",c.held + "   (" + percent(c.stake()) + ")");
            v.field("Daily volume left",""+c.volume());
            v.field("Public shares left",""+c.publicSupply());
            v.field("Order size",amount + " shares");
            v.pair("- 1","delta:-1","+ 1","delta:1");
            v.pair("- 100","delta:-100","+ 100","delta:100");
            v.pair("Set 1","qty:1","Set 10","qty:10");
            v.pair("Set 100","qty:100","Set 1,000","qty:1000");
            v.pair("Max buy","maxbuy","Max sell","maxsell");
            v.pair("Buy  " + money(ask(c,r)),"buy","Sell  " + money(bid(c,r)),"sell");
            v.line("Review before settlement. Brokerage " + percent(r.fee/100d) + " per side.");
        }
        v.heading("Price history");
        if (c.awaitingClose && c.historyCount()>0 && c.quote!=c.close(0))
            v.line("The price reflects a dividend paid during suspension. The chart ends at the last trading close.");
        chart(v,c.historyCount(),c::close,"cr");
        if (c.held>0 || c.dividends>0 || c.realized!=0) {
            v.heading("Your investment");
            if (c.held>0) v.field("Average cost",money(Math.round((double)c.cost/c.held)));
            v.field("Open result",signed(paper(c,r)),change(paper(c,r)));
            v.field("Realized",signed(c.realized),change(c.realized));
            v.field("Dividends received",money(c.dividends));
        }
    }
    private void accounts(View v,Campaign run,Company c) {
        v.heading("Last monthly close");
        if (c.lastClose<c.opened) v.line("First statement due at month end.");
        else {
            v.field("Settled",date(c.lastClose));
            if (c.statementDays>0) v.field("Days accounted for",Integer.toString(c.statementDays));
            v.field("Sales",money(c.revenue));
            v.field("Expenses",money(c.expenses));
            v.field("Profit",signed(c.profit()),change(c.profit()));
            v.field("Dividend pool",money(c.distributed));
            v.field("Your payment",money(c.lastDividend));
        }
        v.heading("Corporate accounts");
        v.field("Shares outstanding",""+c.shares);
        v.field("Strategic block",""+c.strategicShares);
        if (c.spec.founder) v.field("Locked founder shares",""+c.founderLock());
        v.field("Market value",money(c.shares*c.quote));
        v.field("Treasury",money(c.cash));
        v.field("Reserve target",money(c.reserve));
        if (c.arrears>0) v.field("Uncovered loss",money(c.arrears),change(-1));
        if (c.stake()>=c.spec.briefingStake) {
            v.heading("Shareholder briefing");
            v.field("Smoothed monthly earnings",money(Math.round(c.earnings)));
            v.field("Reserve cushion",signed(c.cash-c.reserve),change(c.cash-c.reserve));
            v.field("Since listing",percent(100d*(c.quote-c.spec.price)/c.spec.price));
            if (c.reportMonths>0) {
                v.line("Quarter ending "+date(c.reportDay-1)+" ("+monthlyCloses(c.reportMonths)+")");
                v.field("Sales",money(c.reportSales));
                v.field("Profit",signed(c.reportSales-c.reportCost));
                v.field("Distributed",money(c.reportPool));
            }
        }
        project(v,c,run.book());
        v.heading("Board policy");
        v.field(POLICIES[c.policy],c.payout+"% payout");
        if (c.motion!=0) v.line("Next close: " + POLICIES[c.motion] + " if ownership qualifies.");
        else if (c.stake()<c.spec.boardStake) v.line("Briefing at "+c.spec.briefingStake+
                "%. Board seat at "+c.spec.boardStake+"%. Control at "+c.spec.controlStake+"%.");
        else if (!c.suspended()) {
            v.line("Policy changes at the next monthly meeting. Income pays 75%. Reinvestment pays 15% and increases both sales and costs.");
            v.pair("Income","vote:1","Reinvest","vote:2");
            if (c.stake()>=c.spec.controlStake) {
                v.line("Security adds 2.5% of base expenses to soften shortages and restores the charter payout.");
                v.button("Fund security","vote:3");
            }
        }
    }
    private void projects(View v, Book b) {
        v.title("Capital projects");
        v.line("Existing holders receive a fixed allocation when a project is announced. Select a company to subscribe.");
        v.field("Listings",range());
        pageButtons(v);
        for (Company c : visible()) {
            v.button(c.spec.ticker + "   " + c.spec.project,"pick:"+c.spec.id);
            if (c.offer!=null) v.line("Closes " + date(c.offer.deadline) + ". Reserved " + c.offer.subscribed + " of " + c.offer.entitlement);
            else if (c.buildDays>0) v.line(c.buildDays+" operating days remaining");
            else v.line("Completed: " + c.completed + ". No open offer.");
        }
    }
    private void project(View v,Company c,Book b) {
        v.heading("Investment project");
        v.line(c.spec.project);
        if (c.offer!=null) {
            Offer o=c.offer;
            v.line(o.quantity+" shares at "+money(o.price)+" cr. Closes "+date(o.deadline)+".");
            v.line("Outside investors fill the balance if output reaches 80% and the company retains control without arrears. Otherwise all funds return.");
            v.line("Build time: 90 operating days. Raises capacity and running costs.");
            v.field("Capital sought",money(o.price*o.quantity));
            v.field("Subscribed",o.subscribed+" / "+o.entitlement);
            v.field("Stake after issue",percent(100d*(c.held+o.subscribed)/(c.shares+o.quantity)));
            if (o.entitlement>o.subscribed && !c.suspended()) {
                v.button("Reserve up to "+amount+" shares","subscribe");
                v.button("Reserve entire allocation","allot");
            }
        } else if (c.buildDays>0) {
            v.field("Restricted capital",money(c.projectBudget));
            v.line(c.buildDays+" operating days left. Disruption or occupation pauses construction.");
        } else if (c.spec.founder && !c.publicIssue) {
            if (b.day>=c.nextOffer && !c.suspended()) v.button("Launch public offering","ipo");
            else v.line("Next offering date: "+date(c.nextOffer));
        } else v.line("Completed: "+c.completed+". No offer open.");
    }
    private void charters(View v,Book b) {
        v.title("Colony charters");
        v.line("Invest 700,000 cr for 7,000 founder shares. A local freight business uses the colony's port and its own accounts. It does not withdraw colony income.");
        v.line("5,100 founder shares stay locked. After one day, open the company to offer 3,000 new shares to the public.");
        List<MarketAPI> markets;
        try { markets=Global.getSector().getEconomy().getMarketsCopy(); }
        catch (RuntimeException | LinkageError unavailable) {
            v.line("Colony list unavailable. Refresh to try again.");
            v.button("Refresh","refresh");
            return;
        }
        boolean any=false, unavailable=false;
        for (MarketAPI m : markets) {
            Colony colony;
            try { colony=eligibleColony(m); }
            catch (RuntimeException | LinkageError failure) {
                unavailable=true;
                continue;
            }
            if (colony==null) continue;
            any=true;
            String id = "charter_"+colony.id();
            if (b.stocks.containsKey(id)) v.button(b.stocks.get(id).spec.name,"pick:"+id);
            else v.button("Incorporate at "+colony.name(),"found:"+colony.id());
        }
        if (unavailable) {
            v.line("Some markets could not be checked. Refresh to try again.");
            v.button("Refresh","refresh");
        } else if (!any) v.line("Found or acquire a colony to register a company.");
    }
    private void confirm(View v,Campaign run,Company c) {
        v.title("Review order");
        if (ticket!=null) {
            v.line(c.spec.name);
            v.field(ticket.buy()?"Buy":"Sell",ticket.quantity()+" shares");
            v.field("Price",money(ticket.unit()));
            v.field("Brokerage",money(ticket.fee()));
            v.field("Order total",signed(ticket.transfer()));
            Payment p=run.preview(ticket.transfer());
            v.field("Fleet after settlement",money(Math.round((double)p.balance()*100)));
            if (p.remainder()!=0) v.field("Change on account",money(p.remainder()));
            if (!ticket.buy()) v.field("Realized result",signed(ticket.transfer()-ticket.costOut()));
            v.field("New stake",percent(100d*(c.held+(ticket.buy()?1:-1)*ticket.quantity())/c.shares));
        } else if (proposed.startsWith("reserve:")) {
            int n=number(proposed);
            v.line("Place "+money(c.offer.price*n)+" cr in escrow for "+n+" new "+c.spec.ticker+" shares. Settlement on "+date(c.offer.deadline)+".");
            v.field("New stake if funded",percent(100d*(c.held+c.offer.subscribed+n)/(c.shares+c.offer.quantity)));
        } else if (proposed.startsWith("found:")) {
            v.line("Commit 700,000 cr to the treasury of a new freight charter at "+market(proposed).name()+"?");
        } else if (proposed.startsWith("vote:")) {
            int motion = number(proposed);
            v.line(c.spec.ticker+" board motion for "+POLICIES[motion]+" at month end.");
            v.line(switch (motion) {
                case 1 -> "Distribute up to 75% of profit and end any special spending.";
                case 2 -> "Distribute up to 15%. Increase sales by 3.5% and operating costs by 1.6%.";
                default -> "Reduce the shortage penalty by 55%. Restore the charter payout of "+c.spec.payout+
                        "% and spend an extra "+money(Math.round(c.spec.expenses*.025))+" cr per month before expansion.";
            });
            v.line("The company pays these costs. The motion lapses if you lose the required stake.");
        }
        else v.line("Offer 3,000 new "+c.spec.ticker+" shares at 100 cr each. Your stake will become 70% after a successful issue.");
        v.pair("Confirm","confirm","Cancel","cancel");
    }

    private static int number(String action) { return Integer.parseInt(action.substring(action.indexOf(':')+1)); }
    // Read a fresh snapshot for each screen and again on confirmation.
    private record Colony(String id,String name,String faction,int size) {}
    private static Colony eligibleColony(MarketAPI m) {
        if (m==null || !m.isPlayerOwned() || !m.isInEconomy() || m.isHidden()) return null;
        String id=m.getId();
        if (id==null || id.isBlank()) return null;
        return new Colony(id,Campaign.marketName(m),m.getFactionId(),m.getSize());
    }
    private static Colony market(String action) {
        String id=action.substring(6);
        Colony colony;
        try { colony=eligibleColony(Global.getSector().getEconomy().getMarket(id)); }
        catch (RuntimeException | LinkageError unavailable) {
            throw new IllegalArgumentException("Colony unavailable. No charter funds were spent.",unavailable);
        }
        require(colony!=null && id.equals(colony.id()),"Colony no longer eligible.");
        return colony;
    }
    private void execute(Campaign run) {
        String cmd = proposed;
        require(cmd != null,"Preview expired.");
        run.command(previewVersion,draft -> {
            Company c=draft.stocks.get(selected);
            if (ticket!=null) trade(draft,c,ticket,run.rules,run.fleet());
            else if (cmd.startsWith("reserve:")) subscribe(draft,c,number(cmd),run.fleet());
            else if (cmd.startsWith("vote:")) vote(draft,c,number(cmd));
            else if (cmd.startsWith("found:")) {
                Colony colony=market(cmd);
                charter(draft,colony.id(),colony.name(),colony.faction(),colony.size(),run.fleet());
            } else if (cmd.equals("ipo")) Simulation.openOffer(draft,c,true);
        });
        message = "Confirmed. See account activity and the sector wire.";
    }
    private int maxBuy(Company c,Campaign run) {
        int lo=0, hi=Math.min(c.volume(),c.publicSupply());
        while (lo<hi) {
            int n=(lo+hi+1)/2;
            if (-quote(c,run.rules,true,n).transfer()<=run.fleet()+run.book().wallet) lo=n;
            else hi=n-1;
        }
        return lo;
    }
    private void resetScreen() {
        query=industry="";
        filter=Filter.ALL;
        sort=Sort.LISTED;
        descending=false;
        listingPage=0;
    }
    private String nextIndustry(Book b) {
        TreeSet<String> keys=new TreeSet<>();
        for (Company c:b.stocks.values()) keys.add(MarketData.industry(c));
        String next=keys.higher(industry);
        return next==null ? "" : next;
    }
    private void updateAlert(Campaign run,String cmd) {
        boolean above=cmd.endsWith("High");
        long value=0;
        if (!cmd.startsWith("clear")) {
            String text=targetBox.getText().trim();
            require(text.matches("[0-9]{1,10}([.][0-9]{1,2})?"),"Enter credits with up to two decimal places.");
            value=new java.math.BigDecimal(text).movePointRight(2).longValueExact();
            require(value>0,"Enter a positive price.");
        }
        long price=value;
        run.command(version,draft->priceAlert(draft,draft.stocks.get(selected),above,price));
        message=price==0 ? "Alert cleared." : "Closing price alert set at "+money(price)+" cr.";
    }
    @Override public void buttonPressConfirmed(Object id,IntelUIAPI ui) {
        handleAction(id);
        ui.updateUIForItem(this);
    }
    void handleAction(Object id) {
        if (id instanceof TableRowClickData row) id=row.rowId;
        if (!(id instanceof String cmd)) return;
        Campaign run=Campaign.current();
        if (run==null) return;
        if (run.rules.diagnostics) Global.getLogger(getClass()).info("[StarMarket] Button " + cmd);
        message=null; error=false;
        try {
            if (cmd.equals("confirm")) {
                execute(run);
                proposed=null; ticket=null;
            } else {
                proposed=null; ticket=null;
                Company c=run.book().stocks.get(selected);
                if (searchBox!=null) query=searchBox.getText().strip();
                if (cmd.startsWith("pick:")) {
                    selected=cmd.substring(5);
                    if (!"projects".equals(page)) {
                        int index=rows.indexOf(run.book().stocks.get(selected));
                        if (index>=0) listingPage=index/PAGE_SIZE;
                    }
                    page="company";
                    amount=100;
                }
                else if (cmd.equals("prevPage") || cmd.equals("nextPage")) {
                    int pages=Math.max(1,(rows.size()+PAGE_SIZE-1)/PAGE_SIZE);
                    setRowPage(Math.floorMod(rowPage()+(cmd.equals("nextPage")?1:-1),pages));
                }
                else if (cmd.equals("search")) listingPage=0;
                else if (cmd.equals("reset")) resetScreen();
                else if (cmd.equals("filter")) {
                    filter=Filter.values()[(filter.ordinal()+1)%Filter.values().length];
                    listingPage=0;
                } else if (cmd.equals("sort")) {
                    sort=Sort.values()[(sort.ordinal()+1)%Sort.values().length];
                    listingPage=0;
                } else if (cmd.equals("direction")) { descending=!descending; listingPage=0; }
                else if (cmd.equals("industry")) { industry=nextIndustry(run.book()); listingPage=0; }
                else if (cmd.startsWith("span:")) span=number(cmd);
                else if (cmd.startsWith("index:")) indexKey=cmd.substring(6);
                else if (cmd.equals("browseIndex")) { resetScreen(); industry=indexKey; filter=Filter.ACTIVE; page="board"; }
                else if (cmd.equals("plotValue") || cmd.equals("plotReturn")) plotHoldings=cmd.equals("plotValue");
                else if (cmd.equals("watchToggle")) {
                    run.command(version,draft->watch(draft,draft.stocks.get(selected)));
                    message=c.watched ? "Removed from watched companies. Any alerts remain active." : "Added to watchlist.";
                } else if (Set.of("alertHigh","alertLow","clearHigh","clearLow").contains(cmd)) updateAlert(run,cmd);
                else if (cmd.equals("toggleLocal")) {
                    int before=run.localCount();
                    run.setAutoListings(version,!run.autoListings());
                    message=run.autoListings()?"Automatic listings enabled. Added "+(run.localCount()-before)+" companies.":
                                                "New listings paused. Existing companies remain active.";
                }
                else if (cmd.startsWith("qty:")) amount=number(cmd);
                else if (cmd.startsWith("delta:")) amount=Math.max(1,Math.min(1000000,amount+number(cmd)));
                else if (cmd.equals("maxbuy") || cmd.equals("maxsell")) {
                    int n=cmd.equals("maxbuy")?maxBuy(c,run):Math.min(c.saleLimit(),c.volume());
                    require(n>0,"No eligible shares at this price.");
                    amount=n;
                } else if (cmd.equals("cancel") || cmd.equals("refresh")) { /* redraw */ }
                else if (Set.of("board","portfolio","ledger","news","projects","charters","locals",
                        "company","research","watch","indices").contains(cmd)) page=cmd;
                else {
                    require(run.ready() && version==run.book().revision,"Refresh the exchange before trading.");
                    previewVersion=version;
                    if (cmd.equals("buy") || cmd.equals("sell")) {
                        ticket=quote(c,run.rules,cmd.equals("buy"),amount);
                        require(ticket.transfer()>=0 || -ticket.transfer()<=run.fleet()+run.book().wallet,"Insufficient fleet credits.");
                        proposed=cmd;
                    } else if (cmd.equals("subscribe") || cmd.equals("allot")) {
                        require(c.offer!=null,"Offer has closed.");
                        int n=c.offer.entitlement-c.offer.subscribed;
                        proposed="reserve:"+(cmd.equals("allot")?n:Math.min(n,amount));
                    } else if (cmd.startsWith("found:")) { market(cmd); proposed=cmd; }
                    else if (cmd.startsWith("vote:") || cmd.equals("ipo")) proposed=cmd;
                }
            }
        } catch (RuntimeException ex) {
            proposed=null; ticket=null; error=true;
            message=ex.getMessage()==null?"Unable to process action.":ex.getMessage();
            if (!(ex instanceof IllegalArgumentException)) Global.getLogger(getClass()).warn("StarMarket order",ex);
        }
    }
}
