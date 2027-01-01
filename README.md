# Sector Exchange 1.3.3

By **Gaius Cassius**

A Starsector **0.98.5a-RC10** campaign mod. Buy shares in 32 fictional businesses, earn dividends, subscribe to capital projects, and start a freight company at a colony you own. No additional mods are required.

## Installation

1. Close Starsector. Extract the archive into the game's `mods` directory. Verify that `mods/StarMarket/mod_info.json` and `mods/StarMarket/jars/StarMarket.jar` exist.
2. Enable **Sector Exchange** in the launcher. Start a new game or load a backup copy of a campaign with its usual mods enabled.
3. Open **Command → Exchange** with AshLib enabled. Without AshLib, open **Intel → Trade → Sector Exchange**. Select a listing, set a quantity, and click Buy or Sell. Review the price, fee and ownership change before confirming.

The Command tab was tested with AshLib 2.3.1 and LazyLib 3.0.0. Both libraries are optional for playing. Exchange appears after the other Command tabs. If the top row is full, look beside the Command button at the bottom of the Command screen. Leaving the tab cancels an unconfirmed order.

To keep using Intel with AshLib enabled, set `useCommandTab` to `false` in `data/config/starmarket/settings.json` and restart the game. Both locations use the same saved portfolio.

### Updates in TriOS

TriOS reads `data/config/version/version_files.csv` and `starmarket.version` to check GitHub for newer releases and download the compiled ZIP. The packaged `icon.png` identifies Sector Exchange in the TriOS mod list. No in-game update plugin is required.

If you installed the original 1.3.0 ZIP, install [StarMarket-1.3.3.zip](https://github.com/GaiusCassiusL/Starsector_StarMarket/releases/download/v1.3.3/StarMarket-1.3.3.zip) manually once, then refresh your mod list in TriOS. If you already added the TriOS update files to 1.3.0, you can update directly through TriOS.

### Save compatibility

Keep the mod installed on saves that use it. The campaign stores the financial state and, when using Intel, the exchange entry. Selling your positions does not remove those references. Return to a pre-installation save to play without the mod.

Back up older campaigns before loading them with 1.3.3. The game may show a version warning. Existing positions, subscriptions and price history carry over. Saves from 1.3.0 through 1.3.2 and the final 1.2.0 test build already use the same save format. When upgrading from 1.1.x or earlier, the index, watchlist, portfolio and company news histories start with the upgrade. Annual totals start with the recorded months in the open quarter. Upgrading from 1.0.0 also adds 24 companies at their reference prices. Keep your earlier save if you might return to an older mod version.

If an older campaign missed a quarter close, the upgrade retains the latest verifiable monthly statement from the current quarter. A repaired quarterly report can cover fewer than three months.

The upgrade converts fractional dividends to exact units. If an older save left a whole cent unpaid because of rounding, the exchange credits it once and records a dividend rounding correction in the ledger. This also applies to positions you already sold.

IPG now tracks organics at Cethlenn, including in upgraded saves. If a new fixed listing needs a symbol used by a generated company, the generated company receives a numbered suffix. The Sector wire announces the change. The investment stays with the same company. Historical ledger entries retain the symbol in use at the time.

## Research and alerts

Open **Market overview** and enter part of a ticker, name, market, faction or commodity. Search accepts display names such as Heavy Machinery, Tri-Tachyon and Persean League as well as internal IDs. Click the list and industry filters to cycle through their choices. You can sort by ticker, price, daily movement, ownership or volatility. Clear all restores the original order and shows the full roster.

Daily movement needs two closes and volatility needs three. Private and suspended companies appear at the end of both rankings, along with stocks that have too little price history. When a suspension ends, trading can resume immediately. Rankings wait for the next recorded trading close.

If a faction, commodity or market display name is unavailable, the exchange uses its ID for that label. Colony charters and generated companies use the same fallback. You can still search by ID and trade while the underlying market data is available.

Choose a company and select **Research & alerts**. The chart shows the latest 7, 30 or 90 available closes. Hover over the line to read individual values. Suspensions can leave gaps between recorded prices. The research page also shows company announcements, unpaid losses, trading limits and current operating risks.

- **Volatility** is the standard deviation of up to 30 consecutive percentage changes in the closing price. **Largest fall** measures the biggest percentage decline from a prior peak over the same window. Short histories give less information.
- **Watchlist & alerts** shows watched stocks and any company with a live target. Enter a price in credits above or below the latest close and select the matching direction. Each target fires once on a qualifying active close. Setting an alert also watches the company. Unwatching leaves active targets in place until you clear them. The latest 32 triggered alerts and 16 dispatches per company survive saves.
- **Annual statements** show sales, costs, profit and dividend pools for the previous cycle and the current year to date. They count completed monthly statements. Partial months contribute only recorded earnings.
- **Market indices** start at 1,000 points. Each day, the composite and industry levels change by the average percentage price move of publicly traded members. A charter joins when its IPO succeeds. Its first public close sets the starting price and its second contributes the first return. Suspended stocks sit out until they resume trading. A group with no measurable changes keeps its level. Indices omit dividends. The member count reflects the last close. Select an industry and choose Browse these companies to see its currently trading stocks.
- **Portfolio history** switches between the value of shares at bid and cumulative gains including dividends. Buying shares changes holdings value immediately. Depositing capital does not count as a gain. The charts update at settlement and keep 90 daily points.

## Local listings

In the exchange, choose **Local listings → Enable automatic listings**. This is optional and off by default. It runs a review immediately if one is due. **Stop new listings** pauses future reviews while existing shares, dividends and projects remain active. The choice stays with the save. Toggling it does not reset the review date.

- The exchange can list up to four new companies per review, 30 campaign days apart, up to 16 in total by default. Settlement stops at each review date during fast-forward. Each review sorts market IDs and inspects industries at up to 12 markets, continuing from its previous position. Some reviews may find fewer eligible producers.
- Eligible markets are visible non-player settlements of size 3–12 in the active economy. A working industry must supply a supported commodity. A market can host one generated company alongside fixed companies in different industries. Hidden settlements, damaged industries and duplicate operations are skipped.
- The largest eligible output determines the business. A mining industry can supply ore, organics or volatiles. Modded industries can qualify through supported commodity IDs too. The campaign seed, market size, industry and production determine the initial terms. These companies are fictional and trade under the same rules as the fixed roster.
- Use **Previous** and **Next** for groups of eight on the market overview and capital projects pages. The local listings page links directly to generated companies. Select any company for trading and its chart, which appears below the order ticket after the first daily close.

## Your first trade

Select APC and use **Set 10**. At the opening midpoint of 100 cr, buying ten shares at 100.50 plus a 2.52 commission costs 1,007.52 cr. The first bid is 99.50, so an immediate sale would lose money. Compare the portfolio's marked value with actual sale proceeds on the order screen.

The spread is 0.5% on each side and the broker charges 0.25% of each trade by default. Charges round up to hundredths of a credit. Orders settle in whole shares and purchases and sales share a daily volume limit. Factions and founders may hold shares that cannot be bought. There is no borrowing or short selling.

**Portfolio** shows the cost of remaining shares, current bid value, realized and unrealized gains or losses, dividends, escrow, and change held by the exchange. Average cost includes purchase fees. Selling removes a proportional amount of cost, with the last sale clearing any rounding residue. Marks exclude the future exit commission. Some large credit balances have limited precision in the game. Any untransferable change carries forward to the next settlement.

**Account activity** keeps the latest 80 entries. Running totals survive journal pruning. **Sector wire** keeps 48 dispatches. Dates in the exchange use day/month/cycle.

## What drives returns?

Each business models its own sales, costs, cash reserve and unpaid losses. The model samples actual markets on economy updates. A refinery outage at Nachiketa can help Sindrian fuel exports, but damage to Sindria's own production cuts capacity. A change of control, poor stability, low accessibility, commodity shortages or a war can alter operating results. Output, smoothed earnings and retained cash influence the daily price. Small seeded price changes and news shocks add uncertainty. The graph retains 90 closes.

| Symbol | Business | Principal exposure |
|---|---|---|
| APC | Askonia Petrochem | Sindrian fuel, rival refinery at Nachiketa |
| KZM | Kazeron Strategic Materials | Orbital works and machinery |
| EBP | Eochu Bres Applied Photonics | Luxury goods and light industry |
| CCS | Corvus Colonial Shipping | Asharu port access and supplies |
| VAQ | Volturn Aquaculture | Lobster exports |
| MRT | Mayasuran Reconstruction Trust | Mairaath growth and machinery |
| IPG | Independent Prospecting Guild | Organic resources at Cethlenn |
| SMD | Sector Mutual Defense | Chicomoztoc and Hegemony–League hostilities |
| NFC | Naraka Fuel Cooperative | Nachiketa, fuel |
| GGR | Gilead Grain Reserve | Gilead, food |
| COS | Culann Orbital Systems | Culann, ship hulls |
| JAF | Jangala Agroforestry | Jangala, organics |
| ASC | Asher Steel Combine | Asher, metals |
| EVE | Eventide Estates | Eventide, luxury goods |
| HBC | Hybrasil Bulk Carriers | Eochu Bres, supplies |
| KOC | Kazeron Ore Consortium | Kazeron, transplutonic ore |
| CRX | Cruor Extraction | Cruor, ore |
| TWE | Tartessus Weavers | Tartessus, domestic goods |
| MDC | Madeira Cryogenics | Madeira, volatiles |
| NMS | Nova Maxios Shipwrights | Nova Maxios, ship hulls |
| ATR | Arcadia Tanker Reserve | Citadel Arcadia, volatiles |
| AMR | Agreus Metals Recovery | Agreus, transplutonics |
| FCS | Fikenhild Cold Storage | Fikenhild, food |
| TDM | Tibicena Deep Mines | Tibicena, transplutonic ore |
| BEX | Baetis Exchange | Baetis, luxury goods |
| YSM | Yama Smelting | Yama, metals |
| RDO | Raesvelg Defense Ordnance | Raesvelg, heavy armaments |
| SFT | Sphinx Fuel Transport | Sphinx, fuel |
| YEC | Yesod Energy Cooperative | Yesod, fuel |
| MHO | Mazalot Harvest Office | Mazalot, food |
| SCT | Suddene Consumer Technologies | Suddene, domestic goods |
| AIL | Ailmar Produce Lines | Ailmar, food |

At month end, the company covers its expenses and outstanding losses before sharing profits. Its reserve target limits distributions. You receive the fraction of the dividend pool represented by the shares you hold at the cutoff. Fractions of a cent carry forward for that company, even across a change in share count. The full pool leaves the company, and prices adjust for the payout. A partial first month accrues only the days simulated. A loss or depleted treasury can suspend dividends.

If an underlying market or required definition disappears, trading is suspended. The company keeps your shares and settles the days it operated. A dividend during suspension adjusts the value of your position. The chart, index returns and volatility use trading closes, so the first close after reopening compares with the last close before suspension. Months without any observations leave the last statement in place and pay nothing. Quarterly reports cover only months settled in that quarter. A change of faction control affects operating results while the market exists.

The exchange checks whether a producer's industry actually supplies its listed commodity. Production stoppages reduce output even if imports are available. Shipping companies and brokers can depend on imported goods.

## Projects and ownership

**Capital projects** shows open offers and construction. For ordinary issues the company offers 10% more shares. Holders on the announcement date receive a proportional subscription limit. Select the listing and reserve some or all of your allocation within 20 days. Subscribed funds are held in escrow. Buying ordinary shares from another investor does not finance the project.

On the closing date, simulated outside investors fill the balance if the operating factor is at least 80%, the charter remains secure and arrears are clear. Otherwise you get a refund. A successful issue dilutes holders who did not maintain their stake. All new capital is restricted to construction. After 90 operating days, the expansion increases capacity and expenses. Disruption and occupation delay construction. These projects affect company accounts and leave vanilla industries intact.

| Stake | Rights |
|---|---|
| Any holding | Dividends and eligibility for future subscription allocations |
| 1% | Shareholder briefing, including quarterly figures after a quarter closes |
| 25% | Propose income or reinvestment policy for the next month-end meeting |
| 51% | Also fund security to reduce the effects of shortages |

Only one motion can be pending per company. You must still qualify when the meeting occurs. Income targets 75% distribution. Reinvestment targets 15% and increases both sales and expenses. Security restores the charter payout and costs an additional 2.5% of base expenses. Strategic shareholders maintain their block by subscribing proportionally to new issues. Owning stock never changes planetary ownership.

**Colony charters** lets you invest 700,000 cr in a freight company at a player-owned colony. Your 7,000 founder shares are private until flotation. From the following day, use the listing to offer 3,000 new shares to outside investors at 100 cr each. A successful offering leaves you with 70% ownership and commits 300,000 cr to orbital freight berths. The permanent founder lock is 5,100 shares. There is one charter per colony and a ten-charter limit. This business has separate accounts and never collects the colony's income a second time.

When you confirm incorporation, the exchange rechecks colony ownership and availability and reads the company's operating data. If the colony is no longer eligible or required data is missing, the order is cancelled without charging you.

If a colony cannot be checked, you can still select other available colonies. Use Refresh to retry. If the colony becomes unavailable while reviewing the order, start a new order after it recovers.

The order ticket appears after a successful offering. Board actions remain available while the company is private. At flotation, the chart and volatility calculations start with the first public close. Older saves lack the IPO date, so the upgrade uses completed construction days to identify confirmed public prices. If construction paused, the public chart may initially show fewer closes.

## Performance and settings

Edit `data/config/starmarket/settings.json` with the game closed. Restart to apply changes. One basis point is 0.01%.

| Setting | Default | Purpose |
|---|---:|---|
| background | true | Run the financial model on one reusable worker. Set false for synchronous processing |
| useCommandTab | true | Show Exchange in Command when AshLib is enabled. Set false to use Intel |
| diagnostics | false | Log exchange actions and timing summaries every 30 batches |
| dynamicCompanies | false | Automatic listings for campaigns without an explicit in-game choice |
| maxDynamicCompanies | 16 | Maximum generated companies, 0–32. Lowering the limit preserves existing companies. Zero blocks new admissions |
| notifyPayments | true | Show positive dividend and escrow payments on the campaign screen |
| halfSpreadBps | 50 | Distance from quote to each trading price |
| commissionBps | 25 | Brokerage per side |
| dailyNoiseBps | 35 | Maximum ordinary daily noise |
| priceResponseBps | 1100 | Fraction of the distance to target closed each day |

Live market observations, money transfers, saves and UI stay on the campaign thread. The worker uses copied state and plain values. The operating system chooses its CPU core. Regular economy refreshes read up to eight stocks per frame with a soft 0.25 ms budget, even across date changes. A close waits for any market observations it needs. Loading takes an initial sample and saving finishes outstanding updates before serialization. Discovery stops requesting market lists when disabled or at capacity. Handing off a small calculation can take longer than running it directly. Set `background` to `false` to compare performance on your system.

If a newer economy update arrives before the last refresh finishes, the exchange uses only readings captured for the earlier dates. Unread companies get priority on the next pass. Repeated updates on the same date keep that priority. Companies keep their previous price and accrue no sales or expenses for unobserved days. Month-end still settles earlier earnings and adjusts prices for dividends. Offers that expire without a confirmed operating result refund subscriptions.

Reloading preserves both the unfinished day's readings and the order in which companies will be checked next. The exchange checks live availability immediately for trading and the exchange screens. The next economy update settles the previous interval using the saved readings, even if a market has disappeared or recovered since the last update.

Orders are held during a refresh or pending close. Market reads can finish while the exchange is open and the campaign is paused. Use Refresh to see the result. If a close still needs to settle, advance time briefly. Confirmation rechecks that the company is available before moving credits. A worker failure triggers a synchronous retry. If repeated calculation fails, trading stops to protect the ledger. Check the game log for StarMarket messages.

The definitions in `data/config/starmarket/securities.json` initialize new listings. Optional fields `briefingStake`, `boardStake` and `controlStake` set the percentage thresholds for each company. They default to 1, 25 and 51. Existing companies retain the original charter in their save. Keep stable IDs when adding definitions. Use a new campaign when testing changes to existing businesses.

## Building from source

From a source checkout on Windows, use PowerShell 7 and a JDK supporting `--release 17`. The local defaults use `D:\Starsector\Starsector` and its `jdk-28+29` folder. Override them with `STARSECTOR_HOME` and `STARMARKET_JDK` if needed. Tests use both the game's bundled JRE and the chosen JDK.

```powershell
.\build.ps1
.\build.ps1 -Test
.\build.ps1 -Bench
.\build.ps1 -Package
```

Building the Command adapter requires AshLib at compile time. The script looks for `mods/Ashlib*/jars/ashlib.jar` under the game directory. Set `STARMARKET_ASHLIB` to the full path of the JAR to choose a specific installation. The ZIP excludes AshLib, game libraries and all tests. It is written to `dist/StarMarket-1.3.3.zip`.

For a new release, update the version in `mod_info.json` and `starmarket.version` together. Set `directDownloadURL` to the compiled `StarMarket-X.Y.Z.zip` asset on the corresponding `vX.Y.Z` release. TriOS reads the manifest on `main`, so have the asset available before advertising the new version there.
