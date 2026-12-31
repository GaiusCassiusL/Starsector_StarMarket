package starmarket;

import com.fs.starfarer.api.*;
import com.fs.starfarer.api.campaign.SectorAPI;
import starmarket.model.Book;
import starmarket.ui.ExchangeCommandTab;
import starmarket.ui.ExchangeIntel;

public final class StarMarketPlugin extends BaseModPlugin {
    public static final String KEY = "starmarket.exchange";
    private Config config;
    private Campaign session;

    @Override public void onApplicationLoad() throws Exception {
        String path = "data/config/starmarket/";
        config = new Config(Global.getSettings().loadJSON(path+"settings.json"),
                            Global.getSettings().loadJSON(path+"securities.json"));
        for (String error : config.errors) Global.getLogger(getClass()).warn("[StarMarket] " + error);
    }

    @Override public void onGameLoad(boolean newGame) {
        if (session != null) session.dispose();
        SectorAPI sector = Global.getSector();
        Object saved = sector.getPersistentData().get(KEY);
        Book book;
        if (saved == null) book = new Book(String.valueOf(sector.getSeedString()).hashCode(),Campaign.today());
        else if (saved instanceof Book b) { book = b; book.migrate(); }
        else throw new IllegalStateException("Unrecognized StarMarket data. Original state preserved.");
        registerListings(config,book);

        sector.getPersistentData().put(KEY,book);
        sector.removeTransientScriptsOfClass(Campaign.class);
        sector.getListenerManager().removeListenerOfClass(Campaign.class);
        session = new Campaign(config,book);
        sector.addTransientScript(session);
        sector.getListenerManager().addListener(session,true);
        boolean command=installUI(sector,config.useCommandTab);
        Global.getLogger(getClass()).info("[StarMarket] Campaign loaded, newGame=" + newGame +
            ", companies=" + book.stocks.size() + ", background=" + config.rules.background +
            ", exchange=" + (command ? "Command" : "Intel"));
    }

    static boolean installUI(SectorAPI sector,boolean preferCommand) {
        // Load the optional adapter only after checking the enabled mods. Older saves
        // can have a persistent Intel entry, but the portfolio lives in the Book.
        boolean command=false;
        if (preferCommand && Global.getSettings().getModManager().isModEnabled("ashlib")) {
            try {
                ExchangeCommandTab.install(sector);
                command=true;
            } catch (RuntimeException | LinkageError unavailable) {
                Global.getLogger(StarMarketPlugin.class).warn("[StarMarket] Using Intel instead of Command",unavailable);
            }
        }
        var intel=sector.getIntelManager();
        if (command) {
            for (var entry:new java.util.ArrayList<>(intel.getIntel(ExchangeIntel.class)))
                intel.removeIntel(entry);
        } else if (!intel.hasIntelOfClass(ExchangeIntel.class)) {
            intel.addIntel(new ExchangeIntel(),true);
        }
        return command;
    }

    static void registerListings(Config config, Book book) {
        // Newly added companies must not earn income during a pre-upgrade backlog.
        long opening = book.pending.isEmpty() ? book.day : book.pending.get(book.pending.size()-1).through;
        for (Book.Spec s : config.definitions.values())
            book.stocks.computeIfAbsent(s.id, id -> new Book.Company(s,opening));
        LocalListings.reconcileTickers(book);
    }

    @Override public void beforeGameSave() { if (session != null) session.beforeSave(); }
    @Override public void afterGameSave() { if (session != null) session.saving = false; }
    @Override public void onGameSaveFailed() { afterGameSave(); }
}
