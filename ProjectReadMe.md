# Sector Exchange

Sector Exchange is a **Starsector 0.98.5a-RC10 mod** that adds a playable securities market to the campaign layer. The player can invest in fictional corporations and commercial institutions whose values react to the simulated Sector economy, wars, raids, shortages, colony development, and other campaign events.

See the [implementation guide](IMPLEMENTATION.md) for the build steps, milestone order, and acceptance tests.

This document preserves the original design brief. See [README.md](README.md) for the released features, game controls, configuration, and build commands.

## Project status

The project now includes Java source under `src/starmarket`, campaign definitions under `data/config/starmarket`, and automated tests in `test/starmarket`. Use `./build.ps1 -Package` to rebuild and test the release.

The recommended first target is a small but complete MVP rather than a comprehensive financial simulation.

## Product vision

Add an investment system that feels native to Starsector's setting and campaign loop. Securities should represent chartered companies, combines, guilds, shipping concerns, arms manufacturers, and colonial ventures—not modern real-world corporations pasted into the setting.

The market should reward players who understand the Sector. A player who notices disrupted fuel production, worsening piracy, a faction invasion, or rapid colony growth should be able to form an investment thesis. Randomness may add uncertainty, but it must not be the primary driver of prices.

The feature should complement exploration, trading, raiding, faction warfare, and colony management without becoming a risk-free source of unlimited credits.

## Recommended MVP

Build the first playable release with:

- 8–12 fictional securities tied to vanilla factions, industries, or commodities.
- A Sector Exchange page in the Intel screen, or a market interaction if an Intel implementation proves impractical.
- Current price, recent change, a short company description, and an explanation of major price drivers.
- Market buy and sell orders executed immediately at the displayed quote plus spread/fees.
- A player portfolio showing quantity, average cost, current value, and unrealized profit or loss.
- Daily price updates derived from Sector economy data.
- A limited price-history series suitable for a small chart or textual history.
- Occasional deterministic news shocks.
- Persistent holdings and prices across save/load.
- Configuration-driven security definitions so other mods can add integrations later.

Do not include short selling, margin, options, AI traders, IPOs, or bankruptcies in the first release.

## Core gameplay loop

1. The player reviews company descriptions, economic indicators, and recent news.
2. The player buys securities using campaign credits.
3. Prices update as related markets, industries, factions, and commodities improve or deteriorate.
4. The player receives news explaining significant movements.
5. The player sells for a gain or loss and may receive periodic dividends.

Remote access may eventually require a functioning comm relay, a subscription, or physical access to an exchange-enabled market. For the MVP, global access through Intel is acceptable.

## Economic model

Each security should have a slowly changing **fundamental value** and a quoted **market price**.

Suggested model:

```text
fundamental = base value
            × market-size factor
            × production/export factor
            × stability factor
            × accessibility factor
            × industry-health factor
            × territorial factor

target price = fundamental × event modifiers

new price = previous price
          + mean reversion toward target price
          + bounded deterministic volatility
```

Avoid directly mapping a single statistic to the price. Combining several normalized inputs will produce more stable and interesting behavior.

### Possible inputs

- Population size of associated markets.
- Market stability and accessibility.
- Commodity supply, demand, shortages, and export market share.
- Presence, disruption, or loss of associated industries.
- Faction ownership of important markets.
- Recent raids, blockades, hostilities, invasions, or decivilization.
- Colony growth or contraction.
- Trade-fleet losses and piracy, when accessible through stable APIs.
- Hand-authored events tied to specific companies.

### Determinism

Price updates and news events should be deterministic for a given campaign seed, security ID, and campaign date. Reloading a save must not reroll tomorrow's market result. Persist generated shocks when necessary.

### Manipulation and balance

Players may intentionally affect companies by raiding industries, resolving shortages, or conquering markets. This is desirable emergent gameplay, but it needs safeguards:

- Bid/ask spread and transaction fees.
- Position or order-size limits based on security liquidity.
- Price impact for large orders, if practical.
- Delayed or capped response to economy changes.
- No leverage in the MVP.
- Dividends low enough that passive investing does not eclipse normal campaign income.
- Optional detection or penalties for extreme manipulation in a later release.

## Example securities

These are placeholders and can be renamed to better match Starsector lore.

| Security | Theme | Example price drivers |
|---|---|---|
| Askonia Petrochem | Fuel production | Sindrian fuel output, accessibility, industry disruption |
| Kazeron Strategic Materials | Heavy industry | Heavy armaments and machinery exports, Persean stability |
| Eochu Bres Applied Photonics | High technology | High-tech industry health, Tri-Tachyon market control |
| Corvus Colonial Shipping | Logistics | Accessibility, piracy, trade disruptions |
| Volturn Aquaculture | Luxury exports | Volturnian lobster and luxury-goods performance |
| Mayasuran Reconstruction Trust | Colonial growth | Population growth, stability, construction demand |
| Independent Prospecting Guild | Mining | Ore, transplutonics, organics, and volatile production |
| Sector Mutual Defense | Arms and security | Hostilities, military-industry output, major conflicts |

Avoid using names that imply a canonical relationship unless the lore supports it. Clearly mark invented organizations as original mod content.

## Technical direction

Starsector mods are primarily Java plus JSON/CSV configuration and image assets. Compile against the API bundled with the target Starsector installation. Do not redistribute proprietary game JARs.

Useful API areas are expected to include:

- `Global.getSector().getEconomy()` and `EconomyAPI` for economy access.
- `MarketAPI` and `CommodityOnMarketAPI` for market state.
- An economy-update listener or an `EveryFrameScript` with an interval for scheduled updates.
- `BaseIntelPlugin`, `IntelInfoPlugin`, `TooltipMakerAPI`, and related UI APIs for the exchange interface.
- Sector persistent data, or a serializable campaign script owned by the Sector, for save persistence.
- Campaign listener interfaces for notable events when stable hooks are available.

Use public APIs where possible. If implementation requires classes from `com.fs.starfarer.api.impl`, isolate those dependencies behind small adapters and document them because implementation classes are more likely to change between game versions.

### Recommended package layout

```text
sector-exchange/
├─ mod_info.json
├─ README.md
├─ data/
│  └─ config/
│     └─ sector_exchange/
│        ├─ securities.json
│        └─ settings.json
├─ graphics/
│  └─ sector_exchange/
│     ├─ icons/
│     └─ intel/
└─ src/
   └─ sectorExchange/
      ├─ SectorExchangeModPlugin.java
      ├─ model/
      │  ├─ ExchangeState.java
      │  ├─ SecurityDefinition.java
      │  ├─ SecurityState.java
      │  ├─ Holding.java
      │  └─ PricePoint.java
      ├─ service/
      │  ├─ ExchangeManager.java
      │  ├─ ValuationService.java
      │  ├─ TradingService.java
      │  └─ NewsService.java
      ├─ campaign/
      │  ├─ ExchangeCampaignScript.java
      │  └─ ExchangeEconomyListener.java
      ├─ ui/
      │  └─ ExchangeIntel.java
      └─ integration/
         ├─ VanillaIntegration.java
         └─ NexerelinIntegration.java
```

Follow normal Java package naming conventions when the final mod ID and author namespace are chosen; the mixed-case placeholder above is illustrative only.

## Data model

### Security definition

Configuration that does not normally change during a campaign:

```json
{
  "id": "askonia_petrochem",
  "name": "Askonia Petrochem",
  "ticker": "APC",
  "description": "A fuel extraction and distribution combine.",
  "basePrice": 100,
  "volatility": 0.015,
  "liquidity": 5000,
  "dividendRate": 0.002,
  "factionIds": ["sindrian_diktat"],
  "marketIds": ["sindria"],
  "commodityIds": ["fuel"],
  "industryIds": ["fuelprod"]
}
```

Confirm actual vanilla IDs against the target game's data before using this example.

### Runtime state

Store only durable, serialization-safe values:

- Security ID.
- Current and target price.
- Recent price history.
- Outstanding temporary modifiers.
- Player quantity and average cost.
- Last processed campaign day.
- Deterministic random-state information or persisted future events.
- Schema version for migrations.

Do not persist `MarketAPI`, faction, industry, commodity, UI, or listener object references. Resolve live objects from their IDs after loading. This also makes missing modded content easier to handle.

## Trading rules

For the MVP:

- Trades settle immediately.
- Purchases debit `Global.getSector().getPlayerFleet().getCargo().getCredits()` or the appropriate current credit API.
- Sales credit the same balance.
- Fractional shares are not supported.
- Prices and calculations should use a consistent numeric representation and rounding policy.
- Validate positive quantity, sufficient credits, sufficient holdings, security availability, and overflow boundaries.
- Apply fees exactly once.
- Record enough transaction information to reconstruct average cost accurately.
- Display a confirmation prompt with quantity, quote, fees, and total proceeds/cost.

Choose whether average cost is reduced proportionally on sale or whether lots are tracked. Average-cost accounting is sufficient for the MVP.

## UI requirements

The exchange should visually fit Starsector rather than imitate a modern brokerage application.

Minimum screens or panels:

1. **Market overview** — ticker, name, price, daily change, and a short signal.
2. **Security detail** — description, holdings, recent prices, major economic drivers, and news.
3. **Trade controls** — quantity selection, cost estimate, fee, confirmation, and error feedback.
4. **Portfolio summary** — invested cost, current value, unrealized result, and dividend history.

If a real chart is too costly for the first implementation, use a compact sequence of price points and up/down indicators. Do not let chart work block a functional release.

## Save compatibility and migrations

- Assign a schema version to persisted state.
- Initialize missing fields to safe defaults.
- Preserve state when definitions are added between mod releases.
- Gracefully suspend securities whose required faction, market, commodity, or industry IDs are absent.
- Never delete player holdings silently. If a security becomes unavailable, permit liquidation at a documented fallback value or mark it pending until the dependency returns.
- Ensure that enabling the mod in an existing campaign creates the exchange cleanly.
- Decide and document what happens when disabling the mod with money invested.

## Compatibility goals

### Vanilla

Starsector **0.98.5a-RC10** is the sole game version supported by this project. Compile against its bundled API and establish a vanilla baseline before testing optional mods.

### Nexerelin

Nexerelin support is desirable because market conquests and faction wars are strong price signals. Keep it optional:

- Detect the mod by ID.
- Do not import its classes from the core path unless the integration is isolated and guarded.
- Fall back to periodic ownership comparisons if direct event listeners are unavailable.

### Other faction mods

Support data-driven third-party securities. A compatibility file should be able to define a security using faction, market, industry, and commodity IDs without requiring Java code.

Missing IDs must produce warnings and disable only the affected security—not crash the campaign.

## Logging and diagnostics

Log concise messages for:

- Configuration loading and validation.
- New-game and existing-save initialization.
- Schema migrations.
- Disabled securities and missing dependencies.
- Daily update failures.
- Rejected or completed trades at debug level.

Avoid writing a log entry for every market input during normal play. Provide an optional debug setting that prints valuation components for each security.

## Testing strategy

The economic formulas should be separated from Starsector API calls so they can be unit-tested with simple input objects.

At minimum, test:

- Buying and selling, including fees and insufficient funds.
- Average-cost calculations.
- Deterministic price updates.
- Bounds preventing negative, NaN, or infinite prices.
- Missing referenced content.
- Save/load round trips.
- Enabling the mod in an existing save.
- Multiple days passing in one update.
- Very large credit balances and order quantities.
- A market changing faction or decivilizing.
- An associated industry being disrupted or removed.
- UI behavior at low and high resolutions.

Manual test campaigns should include vanilla-only and Nexerelin-enabled configurations when that integration is implemented.

## Suggested milestones

### Milestone 0 — Environment and API reconnaissance

- Locate the Starsector installation and API JAR/source archive.
- Confirm game/API version and Java/build requirements.
- Identify any existing repository structure and instructions.
- Create the minimal mod manifest and build configuration.
- Prove the mod loads and logs a startup message.

### Milestone 1 — Headless exchange model

- Define securities in configuration.
- Implement persistent exchange state.
- Implement deterministic daily pricing.
- Implement trading and accounting services.
- Add focused tests for pure calculation code.

### Milestone 2 — Minimal playable UI

- Add exchange Intel entry.
- Display securities and portfolio information.
- Implement buy/sell controls with confirmation.
- Verify save/load behavior in game.

### Milestone 3 — Economy coupling

- Read vanilla market and commodity data.
- Produce normalized valuation inputs.
- Show human-readable explanations for large movements.
- Add deterministic news shocks and dividends.

### Milestone 4 — Balance and compatibility

- Tune fees, volatility, liquidity, and returns.
- Test colony manipulation and rapid time advancement.
- Add optional Nexerelin integration.
- Add defensive handling for missing mod content.

### Milestone 5 — Release preparation

- Add finished icons and screenshots.
- Write player-facing installation and usage instructions.
- Package without proprietary dependencies.
- Test on clean installations and representative saves.

## MVP acceptance criteria

The MVP is complete when:

- The mod loads on the target Starsector version without errors.
- A new or existing campaign receives one exchange interface.
- At least eight configured securities are visible.
- The player can buy and sell whole shares with correct credit accounting.
- Holdings and prices survive save/load.
- Prices update at most once per intended campaign interval and are deterministic across reloads.
- At least three real campaign-economy factors influence valuation.
- The UI explains meaningful price changes.
- Missing optional integrations do not crash the game.
- Price and portfolio calculations never yield negative, NaN, or infinite values.

## Open design decisions

Resolve these before polishing the implementation, but do not let them block the initial loadable skeleton:

1. Final mod name, mod ID, Java package, author name, and license.
2. Whether the exchange is always accessible or requires a comm relay/market service.
3. Whether dividends belong in the MVP or the next release.
4. Whether securities represent invented corporations, faction bonds, sector funds, or a mixture.
5. How much direct player manipulation is intentional.
6. Whether prices update daily, weekly, or on economy ticks.
7. Maximum retained price-history length.
8. Whether unavailable securities can be liquidated automatically.
9. Minimum supported UI resolution.
10. Required vs. optional library dependencies.

Recommended defaults are: global Intel access, mixed corporate/fund securities, daily updates, 90 retained daily points, average-cost accounting, no mandatory third-party libraries, and optional dividends after basic trading is stable.

## Historical planning notes for the first implementation

The following starting instructions are retained for context. For ongoing work, use the existing source and test suite.

1. Read this entire file and inspect all workspace files before modifying anything.
2. Look for `AGENTS.md`, existing build files, user changes, and repository status.
3. Confirm the local Starsector version and API rather than assuming examples in this document compile unchanged.
4. Preserve unrelated or pre-existing user work.
5. Use the smallest supported public API surface first.
6. Keep the economic model independent of UI and live API objects.
7. Implement and verify one milestone at a time.
8. Compile after meaningful changes and inspect the Starsector log after in-game tests.
9. Document assumptions and API workarounds near the relevant code.
10. Do not claim the mod works until it has loaded in the game and its save/load behavior has been exercised.

The best first concrete task is **Milestone 0**: inspect the environment, establish the mod skeleton, compile it against the installed API, and verify a startup log entry. If the Starsector installation is unavailable, create only version-neutral project scaffolding and clearly mark all unverified API calls.

## Reference material

- [Starsector intro to modding](https://starsector.wiki.gg/wiki/Intro_to_Modding)
- [Starsector modding index](https://starsector.wiki.gg/wiki/Modding)
- [Economy API package](https://starsectorcommunityapidocs.github.io/CommunityApiDocs/com/fs/starfarer/api/campaign/econ/package-summary.html)
- [MarketAPI reference](https://jaghaimo.github.io/starsector-api/interfacecom_1_1fs_1_1starfarer_1_1api_1_1campaign_1_1econ_1_1MarketAPI.html)
- [Official API example using `BaseIntelPlugin`](https://fractalsoftworks.com/starfarer.api/com/fs/starfarer/api/impl/campaign/intel/bar/events/DeliveryMissionIntel.html)
- [Starsector market overview](https://starsector.wiki.gg/wiki/Market)
- [Starsector commodity economy](https://starsector.wiki.gg/wiki/Commodities)

Some community documentation may lag behind the current release. Treat the API bundled with the target game installation as authoritative.
