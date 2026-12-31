package starmarket;

import java.util.*;
import org.json.*;
import static starmarket.model.Book.*;

public final class Config {
    public final Rules rules = new Rules();
    public final Map<String,Spec> definitions = new LinkedHashMap<>();
    public final List<String> errors = new ArrayList<>();
    public final boolean dynamicCompanies;
    public final boolean useCommandTab;
    public final int maxDynamicCompanies;

    public Config(JSONObject settings, JSONObject data) throws JSONException {
        useCommandTab=settings.optBoolean("useCommandTab",true);
        dynamicCompanies = settings.optBoolean("dynamicCompanies", false);
        maxDynamicCompanies = settings.optInt("maxDynamicCompanies", 16);
        if (maxDynamicCompanies < 0 || maxDynamicCompanies > 32)
            throw new IllegalArgumentException("maxDynamicCompanies must be between 0 and 32");
        rules.background = settings.getBoolean("background");
        rules.diagnostics = settings.getBoolean("diagnostics");
        rules.notify = settings.getBoolean("notifyPayments");
        rules.halfSpread = settings.getInt("halfSpreadBps");
        rules.fee = settings.getInt("commissionBps");
        rules.noise = settings.getInt("dailyNoiseBps");
        rules.response = settings.getInt("priceResponseBps");
        rules.validate();
        JSONArray rows = data.getJSONArray("companies");
        Set<String> symbols = new HashSet<>();
        for (int i=0; i<rows.length(); i++) {
            try {
                JSONObject j = rows.getJSONObject(i);
                Spec d = new Spec();
                d.id = j.getString("id");
                d.name = j.getString("name");
                d.ticker = j.getString("ticker");
                d.description = j.getString("description");
                d.market = j.getString("market");
                d.faction = j.getString("faction");
                d.industry = j.getString("industry");
                d.commodity = j.getString("commodity");
                d.size = j.getInt("size");
                d.price = Math.multiplyExact(j.getLong("price"),100L);
                d.shares = j.getInt("shares");
                d.locked = j.getInt("locked");
                d.liquidity = j.getInt("liquidity");
                d.revenue = Math.multiplyExact(j.getLong("revenue"),100L);
                d.expenses = Math.multiplyExact(j.getLong("expenses"),100L);
                d.payout = j.getInt("payout");
                d.briefingStake = j.optInt("briefingStake",1);
                d.boardStake = j.optInt("boardStake",25);
                d.controlStake = j.optInt("controlStake",51);
                d.project = j.getString("project");
                d.rival = j.optString("rival","");
                d.validate();
                if (d.id.startsWith("charter_") || d.id.startsWith("local_") || d.ticker.matches("CH[0-9]+") ||
                    definitions.containsKey(d.id) || !symbols.add(d.ticker))
                    throw new IllegalArgumentException("Duplicate or reserved ID/ticker " + d.id);
                definitions.put(d.id,d);
            } catch (Exception ex) { errors.add("securities.json row " + (i+1) + ": " + ex.getMessage()); }
        }
        if (definitions.isEmpty()) throw new IllegalArgumentException("No valid listings: " + errors);
    }
}
