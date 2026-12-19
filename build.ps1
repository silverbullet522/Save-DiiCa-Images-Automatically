$ErrorActionPreference = 'Stop'

python -m pip install -r requirements-build.txt
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

python -m PyInstaller --noconfirm --clean --onefile --windowed `
  --name DiiCaDownloader `
  --version-file "$PSScriptRoot/assets/windows-version.txt" `
  --icon "$PSScriptRoot/assets/app.ico" `
  --add-data "$PSScriptRoot/assets/app.ico;assets" `
  --add-data "$PSScriptRoot/assets/collection-stage.webp;assets" `
  --add-data "$PSScriptRoot/assets/collection-night.webp;assets" `
  --add-data "$PSScriptRoot/assets/sounds/*.wav;assets/sounds" `
  --add-data "$PSScriptRoot/assets/NotoSansCJKsc-Regular.ttf;assets" `
  --add-data "$PSScriptRoot/assets/NotoSansCJKsc-Bold.ttf;assets" `
  --add-data "$PSScriptRoot/assets/OFL.txt;assets" `
  --specpath build --workpath build/pyinstaller --distpath dist app.py
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "EXE 已生成：$((Resolve-Path dist/DiiCaDownloader.exe).Path)"
