# StarMarket implementation guide

Build **Sector Exchange** exclusively for **Starsector 0.98.5a-RC10**. Players can own shares, receive dividends, and profit or lose money as the Sector changes. Start with one company and one complete trade. Expand to eight companies once the accounting, save behavior, and performance are measurable.

This is the original build plan for the now implemented 1.0.0 release. [ProjectReadMe.md](ProjectReadMe.md) contains the design brief. The guide's sample files and targets are illustrative. For the current commands and settings use [README.md](README.md). Run `./build.ps1 -Package -Bench` to compile the existing sources, test both runtimes, benchmark and build the archive. Do not overwrite the existing plugin or build script with the initial smoke-test examples below.

## Delivery order

| Stage | Deliverable | Completion test |
|---|---|---|
| [0. Build and load](#0-build-and-load) | A loadable mod with one log message | Start a new campaign and load an existing test save |
| [1. Accounting](#1-accounting) | Standalone Java model and repeatable tests | Buy, receive a dividend, sell part of the position, and reconcile the balance |
| [2. Campaign integration](#2-campaign-integration) | One persistent company and a playable Intel page | Buy, save, reload, sell, and verify fleet credits |
| [3. Economic simulation](#3-economic-simulation) | Eight companies responding to the campaign | A disruption changes earnings, price, and the explanation shown to the player |
| [4. Performance](#4-performance) | Measured update costs and a tested execution strategy | Fast-forward and reload without lost days, stale trades, or duplicated payments |
| [5. Release checks](#5-release-checks) | First playable release | Pass the compatibility, balance, and packaging checks |
| [6. Capital investment](#6-capital-investment) | New share issues and funded projects | Reconcile treasury, ownership dilution, and project outcomes |
| [7. Corporate control](#7-corporate-control) | Shareholder influence and player corporations | Demonstrate a campaign decision with a measurable cost and benefit |

**First release scope.** Use the Intel screen, whole shares, immediate settlement, average cost, daily quotes, monthly earnings and dividends, and 90 daily closing prices. Bring dividends forward from the optional items in the brief so holding a position has a purpose from day one. Defer leverage, short selling, simulated individual traders, corporate bankruptcy, and mandatory library dependencies.

## 0. Build and load

### Confirm the target

The local installation was inspected while preparing this guide.

| Item | Local finding | Development decision |
|---|---|---|
| Game root | `D:\Starsector\Starsector` | Keep the path in a local environment variable |
| Game version | `starsector-core\starsector.log` reports `0.98.5a-RC10` | Use this build for all development, testing, and distribution |
| Runtime | Bundled `jre\release` identifies Java 17. The log reports Java 28 beta during a modded run | Target Java 17 bytecode for the installed API. Test the standard launcher and Mikohime separately |
| Compiler | `jdk-28+29\bin\javac.exe` and `jar.exe` under the game root | Use explicit paths. The system Java on PATH may differ |
| API | `starsector-core\starfarer.api.jar` and `starfarer.api.zip` | Compile against the JAR and inspect the matching source ZIP for contracts |
| Optional integration | Nexerelin is installed | Establish a vanilla baseline in a separate test profile before enabling other mods |

Use disposable campaign saves. Preserve the active mod list and existing saves. Never open a heavily modded save with its required mods disabled. Record the exact game, runtime, and mod list for each test run.

### Create the minimum project

Use `starmarket` as the proposed stable mod ID and Java package. Settle identifiers before publishing saves. Renaming persisted classes, IDs, or keys later requires migration.

```text
StarMarket/
  ProjectReadMe.md
  IMPLEMENTATION.md
  mod_info.json
  src/starmarket/
    StarMarketPlugin.java
    model/          financial state and calculations, plain Java
    campaign/       clock, snapshot collection, credit settlement, saves
    ui/             Intel page and trade confirmation
    integration/    optional mod adapters
  test/starmarket/  standalone tests and scenario fixtures
  data/config/starmarket/
    settings.json
    securities.json
  jars/StarMarket.jar
  build/            local compiler output, excluded from distribution
```

1. Start with the following `mod_info.json`. Replace the author placeholder before distribution.

```json
{
  "id": "starmarket",
  "name": "Sector Exchange",
  "author": "TBD",
  "version": "0.1.0",
  "description": "Own shares in companies affected by the Sector economy.",
  "gameVersion": "0.98.5a-RC10",
  "jars": ["jars/StarMarket.jar"],
  "modPlugin": "starmarket.StarMarketPlugin"
}
```

2. Create `src/starmarket/StarMarketPlugin.java`. Keep the first load independent of configuration, UI, and save state.

```java
package starmarket;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;

public final class StarMarketPlugin extends BaseModPlugin {
    @Override
    public void onGameLoad(boolean newGame) {
        Global.getLogger(StarMarketPlugin.class)
              .info("[StarMarket] Campaign loaded, newGame=" + newGame);
    }
}
```

3. Run this PowerShell block from the project root after creating both files. It builds into a fresh directory to avoid packaging stale classes. Save it as `build.ps1` when implementing the project.

```powershell
$ErrorActionPreference = 'Stop'
if (-not $env:STARSECTOR_HOME) { $env:STARSECTOR_HOME = 'D:\Starsector\Starsector' }
$core = Join-Path $env:STARSECTOR_HOME 'starsector-core'
$jdk = Join-Path $env:STARSECTOR_HOME 'jdk-28+29\bin'
$libs = 'starfarer.api.jar', 'log4j-1.2.9.jar', 'json.jar', 'lwjgl.jar', 'lwjgl_util.jar', 'xstream-1.4.10.jar'
$classpath = ($libs | ForEach-Object { (Resolve-Path (Join-Path $core $_)).Path }) -join ';'
$classes = Join-Path 'build' ([guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $classes, 'jars' -Force | Out-Null
$sources = @(Get-ChildItem -LiteralPath 'src' -Filter '*.java' -Recurse -File | Select-Object -ExpandProperty FullName)
if (!$sources.Count) { throw 'No Java sources found' }
& "$jdk\javac.exe" --release 17 -encoding UTF-8 -proc:none -classpath $classpath -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
& "$jdk\jar.exe" --create --file 'jars/StarMarket.jar' -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'Packaging failed' }
& "$jdk\jar.exe" --list --file 'jars/StarMarket.jar'
```

4. Verify the JAR contains `starmarket/StarMarketPlugin.class`. With the game closed, stage only `mod_info.json` and `jars/StarMarket.jar` under a new `mods/StarMarket/` in the test installation. Preserve the relative paths. Include `data/` once it exists. Never bundle game libraries or JDK files.
5. Enable Sector Exchange, start a campaign, save under a new name, return to the menu, and reload. Search `starsector-core/starsector.log` for `[StarMarket] Campaign loaded`. Expect one entry per load and no related exceptions. If loading fails, check the first exception, manifest class name, JAR layout, and runtime version before adding features.

## 1. Accounting

Keep the model independent of `Global`, campaign objects, wall-clock time, and UI classes. This makes it testable outside Starsector and safe to execute on another thread later.

### Define the data

| Type | Required fields |
|---|---|
| `SecurityDefinition` | Stable ID, ticker, description, base price, outstanding shares, locked shares, liquidity, payout policy, economic exposures |
| `CompanyState` | Available cash, operating reserve target, revenue, expenses, retained earnings, quote, price history, active effects |
| `Holding` | Share count, total remaining cost, cumulative realized result, dividend income |
| `ExchangeState` | Schema version, campaign seed, last settled date and month, quote revision, company and holding maps, bounded journal |
| `EconomySnapshot` | Effective date plus copied numerical indicators, ownership IDs and disruption flags |
| `SimulationResult` | Source revision, covered dates, company changes, dividend entitlements, news reasons |

Use checked integer arithmetic for whole shares and a fixed monetary scale such as 100 subunits per credit. Use a wider intermediate or checked decimal arithmetic for products and ratios. Round at documented boundaries. Carry fractional dividend remainders forward. Allow signed profits and investment results. Reject invalid quantities, nonpositive quotes, overflow, and negative holdings.

### Implement trades

1. Calculate a bid and ask from the published quote and spread. Enforce tradable supply, order limits, and player affordability. Locked shares stay outside the public market.
2. Return a trade preview with side, quantity, execution price, fee, net credits, quote revision, and resulting ownership. Revalidate on confirmation. Refresh an expired preview instead of executing a changed price silently.
3. On purchase, add the entire debit including fees to the holding's cost. Existing holders receive the proceeds through the simulated market. The company's treasury is unchanged.
4. On sale, remove a proportional share of the remaining cost. Deduct the selling fee once. When selling the last share, remove all residual cost to avoid rounding drift.
5. Keep realized results and dividends after the position closes. Label current holdings at the bid and show estimated exit fees separately.

```text
ownership              = shares held / shares outstanding
cost removed           = old remaining cost × shares sold / old quantity
realized result        = net sale proceeds − cost removed
unrealized result      = shares still held × bid − remaining cost
total investment result = cumulative realized + unrealized + dividends received
```

### Implement month-end settlement

Derive net profit from operating revenue less expenses. Apply it to company cash. Limit the dividend pool to the lesser of positive profit times the payout ratio and cash above the reserve target. Suspend payouts during losses or a cash shortfall. Track uncovered losses explicitly if the company runs out of cash. Do not invent a player bailout.

Freeze eligible ownership at the published cutoff. Debit the **entire** dividend pool from company cash, credit the player's fraction, and attribute the rest to outside shareholders. Include the cash reduction in the post-dividend valuation once. Persist the settlement ID, such as company ID plus campaign cycle and month, with the credit change. Replaying that ID must have no effect.

### First automated test

Use a plain Java test runner with assertions enabled or a test-only framework. Compile the model and tests without the game JARs. Start with 200,000 credits, 100,000 outstanding shares, and no share spread beyond the specified test prices.

| Action | Expected result |
|---|---|
| Buy 1,000 shares at 100 with a 500 fee | 99,500 credits left, cost 100,500, ownership 1% |
| Earn 100,000 company profit, distribute 50% with sufficient reserves | 500 credited to the player, fleet balance 100,000 |
| Sell 400 at 110 with a 220 fee | 43,780 received, 40,200 cost removed, 3,580 realized gain |
| Mark 600 remaining shares at a bid of 90 | 60,300 remaining cost, 54,000 market value, 6,300 unrealized loss |
| Reconcile | 143,780 cash + 54,000 shares − 200,000 starting cash = **−2,220** including dividends |

Add tests for multiple buy prices, full liquidation, fees at tiny quantities, overselling, insufficient credits, stale quotes, share limits, dividend suspension, repeated settlement, and the largest supported balance. A rejected order must leave both accounts unchanged.

## 2. Campaign integration

### Establish the save lifecycle

1. In `onApplicationLoad()`, read settings and definitions through `Global.getSettings().loadJSON(...)`. Validate unique IDs, finite values, share counts, payout ratios, and bounds. Report the file, company ID, and field for every error. Check live market references after a sector exists.
2. In `onGameLoad(boolean newGame)`, retrieve `Global.getSector().getPersistentData()` under a namespaced key such as `starmarket.exchange`. If absent, initialize from today's campaign date. An existing save gets no retroactive dividends. Otherwise migrate the stored schema one version at a time. Refuse to overwrite a newer unknown schema.
3. Persist plain state, dates, pending financial inputs, and stable IDs. Rebuild lookup indexes, listeners, UI caches, and workers after loading. Keep executors, futures, live API references, and UI controls out of persistent data and serialized Intel fields.
4. Register one transient campaign script with `addTransientScript` and one transient `EconomyTickListener` with `getListenerManager().addListener(listener, true)`. Check `hasTransientScript` and `hasListenerOfClass` first. Add one Intel entry through `getIntelManager()` after checking `hasIntelOfClass`. A second initialization must be harmless.
5. Resolve dependencies by ID after load. Suspend a listing if a required mod or market is missing. Keep its cost, share count, and last valid quote visible with an explanation. Resume only when dependencies resolve. Treat a confirmed in-world conquest separately from missing data.

### Make one playable interaction

Start with Askonia Petrochem and a fixed bid and ask. Implement a small `BaseIntelPlugin` page showing the company, quote, quantity owned, remaining cost, and cash. Use preset trade sizes of 1, 10, and 100 shares first. Connect `buttonPressConfirmed(...)` to the same tested preview and settlement logic.

Only the campaign thread may touch `Global.getSector().getPlayerFleet().getCargo().getCredits()`. The installed `MutableValue` uses a float. Convert at this boundary, check that the requested debit or credit is representable, and reject unrepresentable trades before changing holdings. Carry unpayable dividend fractions as a saved receivable. Verify the observed balance change, including at high credit balances.

Prepare all changes before applying them in one main-thread operation. Prevent double confirmation. If settlement fails, restore the prior values and report the failure. Refresh the display from committed state.

**Checkpoint.** Buy shares, save, reload twice, and sell. Check one Intel entry, one listener, one script, the expected cost basis, and the exact fleet credit change. Repeat with an existing campaign that has never had the mod enabled.

## 3. Economic simulation

### Connect one business to the Sector

Create `data/config/starmarket/securities.json` with an array of companies. Start with this proposed definition. Confirm the market ID in the test campaign before relying on it.

```json
{
  "companies": [{
    "id": "askonia_petrochem",
    "ticker": "APC",
    "name": "Askonia Petrochem",
    "description": "A fuel producer dependent on Sindrian refinery access.",
    "basePriceCredits": 100,
    "sharesOutstanding": 100000,
    "lockedShares": 60000,
    "dailyVolumeLimit": 2000,
    "payoutRatio": 0.5,
    "openingCashCredits": 1500000,
    "reserveTargetCredits": 500000,
    "baseMonthlyRevenue": 800000,
    "baseMonthlyExpenses": 680000,
    "marketIds": ["sindria"],
    "factionIds": ["sindrian_diktat"],
    "commodityIds": ["fuel"],
    "industryIds": ["fuelprod"]
  }]
}
```

Use the installed ZIP's `Industries`, `Commodities`, and `Factions` constants to verify IDs. Build reverse indexes from market, industry, faction, and commodity IDs to affected companies. Share a single observation across all companies exposed to the same market.

| When | Campaign-thread work | Financial model work |
|---|---|---|
| Load | Resolve tracked markets with `EconomyAPI.getMarket(id)` | Initialize the baseline or restore saved values |
| Economy tick | Read stability, owner, industry disruption and commodity availability or deficit | Accumulate operating conditions weighted by campaign time |
| Event or ownership change | Mark affected entries for refresh, deduplicate repeated signals | Record the effective date and relevant exposure |
| Campaign day changes | Queue each elapsed day in order using the campaign clock | Update prices, volume limits, history and news |
| Month ends | Record cutoff holdings and finalize the month's inputs | Close accounts, determine payouts, and update valuation |
| Intel opens or changes | Read the latest committed state | No economy scan or forced simulation |

Use `EveryFrameScript.advance()` only for cheap clock checks, a bounded amount of collection, and completed work. Return false from `runWhilePaused()`. Use `reportEconomyTick` and `reportEconomyMonthEnd` for economic observations and closing periods. Verify callback order in a test campaign. Route both through one dated queue so the daily script cannot close the same month again.

### Calculate earnings and prices

1. Normalize observations against configured baselines. Use `getStabilityValue()`, `getIndustry(id).isDisrupted()` after a null check, and `getCommodityData(id).getDeficitQuantity()` for the first three inputs. Treat market indicators as proxies, not literal units sold.
2. Separate sales capacity from demand. A rival refinery outage can raise attainable margins if APC can still produce and ship. An outage at APC's own refinery cuts its output. Test both directions.
3. For a first model, multiply baseline revenue by bounded production, demand, and access factors. Split expenses into fixed costs, costs proportional to output, and disruption expenses. Use time-weighted conditions so a raid on the last day affects only the disrupted period.
4. Compute an earnings estimate from several months of profits and a cash adjustment relative to opening reserves. Initialize missing history from the configured baseline. Calibrate a healthy company to start near its base price. Do not count cash twice or multiply a disruption into every factor.
5. Move each daily price partway toward its target, add small bounded noise, then enforce configured price and daily movement limits. Key randomness by saved campaign seed, company ID, date, and event type. Use stable ordering so thread scheduling, map iteration, and reloading cannot change outcomes.
6. Store the top two measured reasons for a significant change. Generate news from those reasons. Keep 90 daily closes in a ring buffer, cap news and journal lengths, and retain cumulative accounting totals independently.

### Expand the exchange

Add the seven other example companies from the brief one at a time. Give each a distinct sensitivity, such as transport disruption, arms demand, luxury exports, or mining output. Check every exposure against the test game's actual data. Label companies as fictional.

Build out the Intel page with a market list, company details, recent history, news, confirmation panel, portfolio, and dividend ledger. Show total cost, ownership percentage, bid, ask, net sale proceeds, realized result, unrealized result, dividends, and the last settled date. Use a textual history if the chart would delay a playable build.

**Checkpoint.** Replay a controlled refinery disruption and recovery. Record the baseline, affected dates, revenue, quote, payout, and news. Confirm unrelated companies stay stable except for their own inputs. Replay from the same save and compare every daily close.

## 4. Performance

The priority is smooth campaign play, including fast-forward on a heavily modded save. Timings below are proposed budgets, not measured results. Build one deterministic model with two possible execution paths.

### Measure the synchronous version first

1. Instrument snapshot collection, calculation, application, UI refresh, queue depth, and oldest pending date separately. Use `System.nanoTime()` for diagnostics only. Aggregate samples and write a periodic summary instead of logging every frame.
2. Compare equivalent runs with the mod disabled, enabled synchronously, and enabled with a worker. Keep the save starting point, speed, camera, mod list, and runtime consistent. Use a pre-installation save for the disabled baseline. Warm up first, run at least three trials over 90 campaign days, and include month ends.
3. Record median, 95th and 99th percentile frame times, worst month-end spikes, real time per campaign month, memory growth, and collection pauses. Test the Intel page open and closed. Stress the standalone model with 8, 50, 150, and 500 synthetic companies.
4. If collecting live data dominates, cache repeated lookups and spread collection across frames. Moving arithmetic to a worker cannot solve expensive game API reads. Never scan all markets per company per frame.

| Proposed budget | Initial target |
|---|---:|
| Idle campaign hook | Under 0.05 ms per frame |
| Snapshot collection | Under 0.5 ms per frame |
| Publishing results | Under 0.5 ms per frame |
| Daily model calculation | Under 10 ms per batch off-thread |
| Monthly model calculation | Under 50 ms per batch off-thread |
| Additional retained memory | Under 50 MB with history buffers filled |

### Add a single background worker

Implement and benchmark this path before choosing the default. Keep the synchronous version as a reference and fallback. Prefer the worker if it reduces frame spikes without changing outcomes. A worker can run on another CPU core at the operating system's discretion. No core affinity or launcher changes are required.

1. **Collect on the campaign thread.** Copy only numbers, IDs, flags, and dated observations into immutable inputs. Freeze the record-date share counts for dividends. Never pass live sector, market, fleet, UI, or mutable portfolio objects to the worker.
2. **Submit bounded work.** Use one reusable single-thread executor with at most one job in flight. The campaign coordinator owns the ordered backlog. Combine unchanged days into date ranges and coalesce redundant refreshes. Preserve every financial cutoff and dated event. If the backlog grows, suspend optional forecasts and process bounded catch-up batches. Never drop a settlement.
3. **Calculate in isolation.** The worker runs the plain Java model and returns deltas tagged with the campaign session, source revision, and covered dates. It cannot touch `Global`, move credits, publish Intel, or write saves.
4. **Commit without waiting.** Poll a completion queue on the campaign thread. Never wait on an unfinished future. Reject results from an old session, already settled dates, or incompatible revisions. Requeue any uncommitted inputs. Apply company changes and dated entitlements once. Never overwrite newer player trades with an old portfolio snapshot.
5. **Protect trading.** Keep the last committed prices visible. Mark them as pending and disable confirmation when a due price update or ownership cutoff has not settled. Requote before accepting an order. Do not let a slow worker create a stale-price exploit.
6. **Handle saves and reloads.** Keep uncommitted inputs, including those in flight, in plain saveable state until applied. In `beforeGameSave()`, pause publication and save the committed ledger plus pending inputs. Resume in both `afterGameSave()` and `onGameSaveFailed()`. On load, invalidate the old session, cancel obsolete tasks, rebuild transient resources and replay pending data once. Never serialize or wait for a worker.
7. **Handle failures.** Shut down the old executor on campaign replacement and verify the available menu or unload lifecycle before relying on a cleanup callback. Use a daemon worker with idle expiry and no reference to the campaign. On worker failure, log the affected dates, retry the same inputs synchronously in small batches, and suspend trading if the model itself fails.

**Checkpoint.** Compare the full ledger and price history for the same scripted events in both modes. Inject a delayed worker, duplicate result, calculation exception, save failure, load during processing, campaign switch, and multiple elapsed months. Require identical final balances, no missing dates, no duplicate dividends, and no accumulation of worker threads.

## 5. Release checks

Run all checks on **0.98.5a-RC10**. Use the same mod JAR for each runtime. Record the test environment, expected outcome, observed outcome, and relevant log excerpt for any failure.

### Campaign test matrix

- [ ] **Standard launcher, vanilla plus StarMarket.** Start a new game and enable the mod in a copy of an existing vanilla campaign. Verify eight listings, one exchange entry, working transactions, and no dependency on other mods.
- [ ] **Mikohime runtime.** Repeat loading, trading, fast-forward, and month-end settlement. Compare results with the standard runtime using identical economic inputs.
- [ ] **Optional Nexerelin profile.** Check `isModEnabled("nexerelin")` before initializing an adapter. Start with periodic market-owner comparisons. Verify an ownership change affects only exposed companies. Keep optional classes out of the base loading path.
- [ ] **Missing content.** Use a test definition with an unavailable market or faction. Verify a useful warning, preserved ownership, and continued trading in unrelated companies.
- [ ] **UI and credit safety.** Test low and high resolutions, zero credits, large balances, rapid repeated clicks, insufficient shares, and a changed quote between preview and confirmation.
- [ ] **Save integrity.** Round-trip holdings, cost, history, dividend dates, pending inputs, and realized results. Test adding a company and migrating the mod's own state on an existing save.
- [ ] **Economic balance.** Check buying and reselling immediately, trading around the dividend cutoff, repeat raids, rapid time advancement, and one full campaign year of passive income. Fix any risk-free repeatable profit or duplicated payment.
- [ ] **Performance.** Attach timing results from stage 4. Confirm stable memory after history fills, no continuous work while paused, and no new campaign jobs during combat.

### Package the first playable build

1. Finalize the author, license, version, mod ID, and supported game build. Keep the manifest, documentation, and release notes consistent.
2. Create a distribution archive with one top-level `StarMarket/` directory containing the manifest, mod JAR, configuration, referenced assets, player README, license, and changelog. Exclude source build output, test fixtures, local paths, saves, logs, and game binaries.
3. Explain installation, exchange access, trading costs, payout timing, suspended listings, and save backups. Until safe removal has been tested, advise players to retain the mod on active saves or return to a pre-installation backup. Selling shares alone does not clear serialized Intel entries.
4. Extract the archive into a clean test profile. Verify the launcher recognizes it, the plugin loads, a trade survives reload, and the next dividend pays once. Tag the release only after this clean-install test passes.

## 6. Capital investment

Add capital raising after ordinary trading is reliable. A purchase of existing shares transfers ownership. A subscription to a new issue finances the company and increases outstanding shares.

1. **Offer a specific project.** Define the required capital, new share count, subscription price, deadline, eligible owners, construction time, affected markets, operating costs, and success or failure conditions. Start with a shipping company opening a second route.
2. **Reserve subscriptions.** Snapshot existing holdings at the record date and offer proportional allocations. Move confirmed payments into escrow. Include escrow in the portfolio and save data. Define how outside subscriptions fill the remaining offer without simulating individual traders.
3. **Close once.** On failure, refund escrow without creating shares. On success, convert escrow into company cash, issue shares, update shareholder cost and share counts, and recompute ownership. Keep proceeds out of operating profit and dividends. Adjust valuation for both the additional assets and the larger share count.
4. **Construct and operate.** Commit the funds to construction once. Persist progress, delays, and disruptions. Change revenue or risk only when the project comes online. Start with a modeled benefit inside StarMarket. Modifying real colony industries requires separate balancing and integration tests.
5. **Report the outcome.** Show funds raised, ownership before and after, expected completion, and subsequent earnings. Test saving while subscribed, closing twice, failed funding, and destruction of the project market during construction.

**Acceptance example.** Start with 100,000 shares and a player holding 10,000. Issue 25,000 shares at 100 credits. Full subscription raises 2,500,000 credits. Skipping the offer reduces ownership from 10% to 8%. Buying 2,500 new shares costs 250,000 credits and preserves 10%. A failed issue must restore the original cash and share counts.

## 7. Corporate control

Introduce these capabilities separately so each can be tested and balanced.

1. **Shareholder privileges.** Configure thresholds per company. Start with reports, contacts, and investment opportunities. Reevaluate after trades and dilution. Guard against repeatedly claiming a benefit by crossing a threshold.
2. **Board decisions.** Let qualifying investors influence dividend policy, expansion priorities, or security spending. Apply changes at a scheduled meeting. Show the cash cost and expected operating effect before confirmation.
3. **Controlling interests.** Enforce locked strategic holdings. A company with 60% permanently held by a faction cannot be acquired through the public exchange. Corporate control alone grants no planetary sovereignty.
4. **Player corporations.** Separate personal credits, colony revenue, corporate treasury, and outside shareholder claims. Transfer each cash flow once. Test a public offering, construction spending, a loss-making month, and dividend payments to outside owners before adding buybacks or mergers.

For each extension, add a schema migration, a deterministic scenario test, a save/load test, and a performance comparison against the previous release. Keep the stage 1 accounting example and stage 4 replay tests as regression checks.
