$ProgressPreference='SilentlyContinue'
$ErrorActionPreference='Stop'
$lib=Join-Path $PWD '.local/mooc-p0/lib'
[void][IO.Directory]::CreateDirectory($lib)
$packages=@('com/microsoft/playwright/playwright/1.55.0','com/microsoft/playwright/driver/1.55.0','com/microsoft/playwright/driver-bundle/1.55.0','com/google/code/gson/gson/2.12.1','org/java-websocket/Java-WebSocket/1.6.0','org/slf4j/slf4j-api/2.0.17','org/slf4j/slf4j-simple/2.0.17')
foreach($pkg in $packages){
 $parts=$pkg.Split('/')
 $name=$parts[-2]+'-'+$parts[-1]+'.jar'
 $url="https://repo.maven.apache.org/maven2/$pkg/$name"
 $dest=Join-Path $lib $name
 $sum=([string](Invoke-WebRequest "$url.sha1" -TimeoutSec 20).Content).Trim()
 if($sum -notmatch '^[0-9a-fA-F]{40}$'){throw 'no checksum'}
 if(!(Test-Path $dest) -or (Get-FileHash $dest -Algorithm SHA1).Hash -ne $sum){
  Invoke-WebRequest -Uri $url -OutFile "$dest.part" -TimeoutSec 180
  if((Get-FileHash "$dest.part" -Algorithm SHA1).Hash -ne $sum){throw 'checksum mismatch'}
  Move-Item -LiteralPath "$dest.part" -Destination $dest -Force
 }
 "$name verified"
}
