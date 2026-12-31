package starmarket.ui;

import ashlib.data.plugins.coreui.CommandTabListener;
import ashlib.data.plugins.coreui.CommandTabTracker;
import ashlib.data.plugins.coreui.CommandUIPlugin;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.ui.*;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Function;

/** Optional AshLib integration. The listener and its panels live only in the current session. */
public final class ExchangeCommandTab implements CommandTabListener {
    private static final String NAME="Exchange";
    private float width, height;
    private String anchor;
    private Panel panel;

    public static void install(SectorAPI sector) {
        var listeners=sector.getListenerManager();
        listeners.removeListenerOfClass(ExchangeCommandTab.class);
        listeners.addListener(new ExchangeCommandTab(),true);
    }

    @Override public String getNameForTab() { return NAME; }
    @Override public String getButtonToReplace() { return null; }
    @Override public int getOrder() { return Integer.MAX_VALUE; }
    @Override public int getKeyBind() { return 0; }
    @Override public float getWidthOfButton() { return 102f; }
    @Override public boolean shouldButtonBeEnabled() { return true; }

    @Override public String getButtonToBePlacedNear() {
        // AshLib places a new tab directly after the named button, without shifting its neighbors.
        if (anchor==null) {
            var tabs=Global.getSector().getListenerManager().getListeners(CommandTabListener.class);
            anchor=rightmost(tabs,CommandTabTracker::tryToGetButtonProd);
        }
        return anchor;
    }
    static String rightmost(Collection<CommandTabListener> tabs, Function<String,ButtonAPI> find) {
        var names=new LinkedHashSet<>(List.of("colonies","income","doctrine & blueprints","custom production"));
        for (CommandTabListener tab:tabs) {
            String name=tab.getNameForTab();
            if (name!=null && !name.isBlank() && !NAME.equalsIgnoreCase(name)) names.add(name);
        }
        float right=Float.NEGATIVE_INFINITY;
        String last="custom production";
        for (String name:names) {
            ButtonAPI button=find.apply(name);
            if (button==null) continue;
            PositionAPI p=button.getPosition();
            float edge=p.getX()+p.getWidth();
            if (edge>right) { last=name; right=edge; }
        }
        return last;
    }
    @Override public TooltipMakerAPI.TooltipCreator getTooltipCreatorForButton() {
        return new TooltipMakerAPI.TooltipCreator() {
            public boolean isTooltipExpandable(Object param) { return false; }
            public float getTooltipWidth(Object param) { return 300; }
            public void createTooltip(TooltipMakerAPI t,boolean expanded,Object param) {
                t.addTitle("Sector Exchange");
                t.addPara("Trade shares, track your portfolio and finance company projects.",5);
            }
        };
    }
    @Override public void performRecalculations(UIComponentAPI reference) {
        if (anchor!=null) {
            ButtonAPI button=CommandTabTracker.tryToGetButtonProd(NAME);
            if (button!=null) placeButton(button.getPosition(),Global.getSettings().getScreenWidth(),
                    Global.getSettings().getScreenHeight());
        }
        anchor=null;
        PositionAPI p=reference.getPosition();
        width=p.getWidth();
        height=p.getHeight();
    }
    static void placeButton(PositionAPI button,float screenWidth,float screenHeight) {
        // Leave the top-right version and help controls clear. In crowded layouts
        // use the free strip just to the right of the bottom Command button.
        if (button.getX()+button.getWidth()>screenWidth-160f)
            button.inTL(914f,screenHeight-29f);
    }
    @Override public CommandUIPlugin createPlugin() {
        panel=new Panel(width,height);
        return panel;
    }
    @Override public void performRefresh(ButtonAPI tab) {
        if (panel!=null && (tab==null || !NAME.equalsIgnoreCase(tab.getText()))) panel.leave();
    }

    static final class Panel extends CommandUIPlugin {
        private ExchangeIntel view;
        private boolean dirty=true;
        Panel(float width,float height) { super(width,height); }

        // AshLib constructs every registered tab on opening Command. Build the exchange
        // only when its panel is actually attached, then redraw only after an action.
        @Override public void init(String state,Object parent) {}
        @Override public void advance(float amount) {
            if (!dirty) return;
            dirty=false;
            if (view==null) view=new ExchangeIntel();
            mainPanel.clearChildren();
            PositionAPI p=mainPanel.getPosition();
            // AshLib bottom-aligns the outer panel. Keep its origin, then shorten
            // the scrollers to leave room for the game's bottom navigation.
            float contentHeight=Math.min(p.getHeight(),Global.getSettings().getScreenHeight()-62f);
            view.renderExchange(mainPanel,p.getWidth(),contentHeight,this::action);
        }
        private void action(Object data,Object source) {
            // A native button carries its action ID as custom data. Clickable rows
            // instead send their TableRowClickData directly through the delegate.
            if (source instanceof ButtonAPI button && button.getCustomData()!=null) data=button.getCustomData();
            if (data instanceof ButtonAPI button) data=button.getCustomData();
            buttonPressed(data);
        }
        @Override public void buttonPressed(Object id) {
            if (dirty || view==null) return;
            dirty=true;
            view.handleAction(id);
        }
        void leave() {
            if (view!=null) view.cancelPreview();
            dirty=true;
        }
        @Override public void clearUI(boolean closing) {
            view=null;
            mainPanel.clearChildren();
            dirty=true;
        }
    }
}
