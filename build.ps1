param([switch]$Test, [switch]$Package, [switch]$Bench)
$ErrorActionPreference = 'Stop'

function Confirm-StarMarketVersion([string]$Folder) {
    $info = Get-Content -LiteralPath (Join-Path $Folder 'mod_info.json') -Raw | ConvertFrom-Json
    $file = "$($info.id).version"
    $csv = Get-Content -LiteralPath (Join-Path $Folder 'data/config/version/version_files.csv')
    if ($csv[0] -cne 'version file' -or $csv[1] -cne $file) {
        throw "TriOS must be able to find $file in version_files.csv"
    }
    $check = Get-Content -LiteralPath (Join-Path $Folder $file) -Raw | ConvertFrom-Json
    $v = $info.version
    $version = "$($v.major).$($v.minor).$($v.patch)"
    $repo = 'GaiusCassiusL/Starsector_StarMarket'
    $raw = "https://raw.githubusercontent.com/$repo/main"
    if ($check.modName -cne $info.name -or
        $check.modVersion.major -ne $v.major -or $check.modVersion.minor -ne $v.minor -or
        $check.modVersion.patch -ne $v.patch -or
        $check.masterVersionFile -cne "$raw/$file" -or $check.changelogURL -cne "$raw/CHANGELOG.md" -or
        $check.directDownloadURL -cne "https://github.com/$repo/releases/download/v$version/StarMarket-$version.zip") {
        throw "Update $file to match mod_info.json and the v$version release URLs"
    }
    return $version
}

function Confirm-StarMarketPackage([string]$Archive, [string]$Folder) {
    $expected = @{}
    foreach ($file in Get-ChildItem -LiteralPath $Folder -File -Recurse) {
        $name = 'StarMarket/' + [IO.Path]::GetRelativePath($Folder,$file.FullName).Replace('\','/')
        $expected[$name] = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash
    }
    $zip = [IO.Compression.ZipFile]::OpenRead($Archive)
    try {
        foreach ($entry in $zip.Entries) {
            if (!$entry.Name) { continue }
            $name = $entry.FullName.Replace('\','/')
            if (!$expected.ContainsKey($name)) { throw "Unexpected or duplicate file in package: $name" }
            $stream = $entry.Open()
            try { $hash = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash }
            finally { $stream.Dispose() }
            if ($hash -ne $expected[$name]) { throw "Invalid packaged file: $name" }
            $expected.Remove($name)
        }
        if ($expected.Count) { throw "Missing files in package: $($expected.Keys -join ', ')" }
    } finally { $zip.Dispose() }
}

Push-Location $PSScriptRoot
try {
    $version = Confirm-StarMarketVersion $PSScriptRoot
    $game = if ($env:STARSECTOR_HOME) { $env:STARSECTOR_HOME } else { 'D:\Starsector\Starsector' }
    $core = Join-Path $game 'starsector-core'
    $jdk = if ($env:STARMARKET_JDK) { $env:STARMARKET_JDK } else { Join-Path $game 'jdk-28+29' }
    $bin = Join-Path $jdk 'bin'
    $libs = 'starfarer.api.jar','log4j-1.2.9.jar','json.jar','lwjgl.jar','lwjgl_util.jar','xstream-1.4.10.jar'
    $cp = ($libs | ForEach-Object { (Resolve-Path (Join-Path $core $_)).Path }) -join ';'
    # Compile the optional Command adapter against the installed library. Never bundle it.
    $ashlib = $env:STARMARKET_ASHLIB
    if (!$ashlib) {
        $ashlib = Get-ChildItem -Path (Join-Path $game 'mods/Ashlib*/jars/ashlib.jar') -File |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1 -ExpandProperty FullName
    }
    if (!$ashlib -or !(Test-Path -LiteralPath $ashlib -PathType Leaf)) {
        throw 'Set STARMARKET_ASHLIB to the path of AshLib 2.3.1 jars/ashlib.jar to compile the Command tab.'
    }
    $cp += ";$ashlib"
    $target = Join-Path 'build' ([guid]::NewGuid().ToString('N'))
    $classes = Join-Path $target 'main'
    $testClasses = Join-Path $target 'tests'
    New-Item -ItemType Directory -Path $classes,$testClasses,'jars' -Force | Out-Null
    $source = @(Get-ChildItem -LiteralPath src -Filter '*.java' -Recurse -File | Select-Object -ExpandProperty FullName)
    & "$bin\javac.exe" --release 17 -encoding UTF-8 -proc:none -classpath $cp -d $classes @source
    if ($LASTEXITCODE) { throw 'Compilation failed' }
    & "$bin\jar.exe" --create --file 'jars/StarMarket.jar' -C $classes .
    if ($LASTEXITCODE) { throw 'Packaging failed' }
    if ($Test -or $Package -or $Bench) {
        $tests = @(Get-ChildItem -LiteralPath test -Filter '*.java' -Recurse -File | Select-Object -ExpandProperty FullName)
        & "$bin\javac.exe" --release 17 -encoding UTF-8 -proc:none -classpath "$cp;jars/StarMarket.jar" -d $testClasses @tests
        if ($LASTEXITCODE) { throw 'Test compilation failed' }
        $opts = @('-ea','--add-opens=java.base/java.util=ALL-UNNAMED','--add-opens=java.base/java.lang.reflect=ALL-UNNAMED','--add-opens=java.base/java.text=ALL-UNNAMED','--add-opens=java.desktop/java.awt.font=ALL-UNNAMED','-cp',"$testClasses;jars/StarMarket.jar;$core\*;$ashlib")
        foreach ($j in @("$game\jre\bin\java.exe","$bin\java.exe")) {
            & $j @opts starmarket.Tests $game
            if ($LASTEXITCODE) { throw "Tests failed on $j" }
        }
        $miko = Join-Path $game 'mikohime\xstream-1.4.21_miko.jar'
        if (Test-Path -LiteralPath $miko -PathType Leaf) {
            $mikoOpts = $opts.Clone()
            $mikoOpts[-1] = "$miko;$($opts[-1])"
            & "$bin\java.exe" @mikoOpts starmarket.Tests $game
            if ($LASTEXITCODE) { throw 'Mikohime serialization tests failed' }
        }
        if ($Bench) {
            & "$game\jre\bin\java.exe" @opts starmarket.Bench
            if ($LASTEXITCODE) { throw 'Benchmark failed' }
        }
    }
    if ($Package) {
        $folder = Join-Path $target 'StarMarket'
        New-Item -ItemType Directory -Path "$folder\jars",'dist' -Force | Out-Null
        Copy-Item -LiteralPath 'jars\StarMarket.jar' -Destination "$folder\jars"
        Copy-Item -LiteralPath 'mod_info.json','icon.png','starmarket.version','data','README.md','CHANGELOG.md','LICENSE.txt' -Destination $folder -Recurse
        $version = Confirm-StarMarketVersion $folder
        $archive = Join-Path $PSScriptRoot "dist\StarMarket-$version.zip"
        Compress-Archive -LiteralPath $folder -DestinationPath $archive -Force
        Confirm-StarMarketPackage $archive (Resolve-Path -LiteralPath $folder).Path
        Write-Output "Verified $archive"
    }
} finally { Pop-Location }
