# Sector Exchange release notes

## 1.3.3

- Sector Exchange now credits **Gaius Cassius** in TriOS and the Starsector launcher.
- Gameplay and the save format are unchanged from 1.3.2.

## 1.3.2

- TriOS now shows a dedicated Sector Exchange icon in the mod list.
- Gameplay and the save format are unchanged from 1.3.1.

## 1.3.1

- TriOS can now check for updates, download the compiled release ZIP and display the changelog.
- If you installed the original 1.3.0 ZIP, install 1.3.1 manually once to enable future checks. If you already added the TriOS files to 1.3.0, you can update through TriOS.
- Gameplay and the save format are unchanged from 1.3.0.

## 1.3.0

This release includes the features and fixes from the 1.2.0 test builds for Starsector 0.98.5a-RC10. It keeps the final test build's save format.

- Open the exchange from Command with AshLib enabled. Without AshLib, or with `useCommandTab` disabled, open it from Intel. Both views share the same portfolio and order checks.
- Preserve the current day's market readings and the priority of unread companies across reloads. A change in live availability can affect new orders without changing an earlier subscription outcome or dividend.
- Keep other colonies available when one colony cannot be checked. Cancel an unreadable charter preview before charging the player.
- Inspect 7, 30 and 90 closing prices and hover to read a single point.
- Compare the Sector composite and industry price indices. Browse the companies behind an industry.
- Track daily holdings value and cumulative returns at bid.
- Watch companies, set one-shot upper and lower price alerts, and review triggered alerts.
- Search listings and filter by industry, availability, ownership or watchlist. Sort by price, ticker, movement, stake or volatility.
- Read company news, previous and current cycle statements, volatility, peak-to-trough declines and operating warnings.
- Keep the exchange running if an alert or payment message fails to display. Repeated updates on one date preserve the refresh order.
- Exclude private charters from public indices until a successful IPO. Search by faction and commodity display names. Put unavailable daily changes and volatility estimates last in either sort direction.
- Start a charter's public chart and rankings at flotation. Hide its order ticket until the IPO succeeds. Wait for a fresh close before ranking a stock after a suspension.
- Validate the colony and its operating data before investing 700,000 cr in a new charter. Use market IDs for missing display names in charter screens and local listings.
- Continue paying earned dividends during suspensions. Adjust portfolio values without recording an extra trading close or qualifying a stock for volatility rankings early.
- Use fallback labels when a display name fails to load so that trading, earnings and dividends continue.
- Upgrade existing books to schema 9. Carry fractional dividends exactly across share issues and correct cents left unpaid by earlier rounding. Preserve holdings and price histories. When upgrading from 1.1.x, new research histories start at upgrade and annual accounting retains the open quarter's recorded statements.

## 1.1.2

- Separate economy updates by date. A later recovery can no longer generate sales or dividends for an earlier outage. Unread companies go first if the next update interrupts a refresh.
- Hold orders while refreshing listings, finish reads while paused, and recheck availability on confirmation.
- Run automatic listing reviews at each scheduled settlement date, including during fast-forward and backlog replay.
- Sort markets by ID before applying the discovery cursor so a different enumeration order produces the same listings.
- Check for missed quarter boundaries when upgrading older saves, including 1.1.1. Preserve the latest identifiable statement in a mixed quarter without changing past payouts.

## 1.1.1

- Preserve outstanding economy notifications and partially sampled updates through save and reload.
- Keep regular market reads to eight listings per frame across date changes. Defer affected closes until their observations are complete.
- Settle accrued income and losses during suspensions. Close quarterly reports on schedule and show the number of days in new statements.
- Correct IPG's commodity to organics for both new and existing campaigns. Check actual local output for producers.
- Resolve ticker conflicts when loading an expanded roster. Keep existing holdings and announce any symbol changes on the Sector wire.

Earlier versions discarded some monthly data during suspensions. The upgrade cannot recover those missing amounts. It discards invalid reports longer than three months and keeps the latest identifiable statement when a running total spans multiple quarters. No historical dividends are reissued.

## 1.1.0

- Added 24 companies to bring the fixed roster to 32, including food producers, shipyards, fuel cooperatives, manufacturers and refiners.
- Added optional local listings from productive industries. Enable or stop automatic listings per campaign in Intel. The default limit is 16 additional companies.
- Split the overview, sidebar and capital projects into groups of eight. Local listings also has direct links to generated companies.
- Spread routine economy observations over multiple frames. Limited each discovery review to 12 market inspections and four new companies.
- Upgraded 1.0 saves without changing existing positions. Keep a backup before loading a previous save. Newly introduced companies begin with no historical earnings.

## 1.0.0

- Added the Intel exchange, eight fictional companies, buy and sell previews, holdings, account activity and news.
- Added daily prices, 90-close graphs, operating accounts, monthly payouts, and quarterly reports for major shareholders.
- Added rights offerings, project funding, construction, board policy and player colony charters.
- Added a single background worker, deterministic replay, synchronous fallback and saved pending settlements.
- Targets Starsector 0.98.5a-RC10. No external library mods required.
