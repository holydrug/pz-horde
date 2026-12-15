# pz-horde: установка, удаление и выключатель патча. Запускается файлами .cmd рядом.
param([string]$Action='install',[string]$Game='',[switch]$Quiet,[switch]$Elevated)
$ErrorActionPreference='Stop'
try{ [Console]::OutputEncoding=[Text.Encoding]::UTF8 }catch{}
$Jar='pz-horde.jar'; $Off='pz-horde.off'; $Note='pz-horde-readme.txt'; $Bak='.before-pz-horde'
$Dlls='java.dll','jli.dll' # без них рядом с ProjectZomboid64.exe Java не загружает патч, игра закрывается с кодом 1
$JsonLine='"-javaagent:pz-horde.jar"'; $BatArg=' -javaagent:pz-horde.jar'
$Here=Split-Path -Parent $MyInvocation.MyCommand.Path
$L1=[Text.Encoding]::GetEncoding(28591) # байт = символ: файл игры меняется ровно на нашу вставку

function Say($t,$c='Gray'){ Write-Host $t -ForegroundColor $c }
function Done($code){ if(-not $Quiet){ Write-Host ''; Read-Host 'Нажмите Enter, чтобы закрыть' | Out-Null }; exit $code }
function Stop-With($t){ Say $t 'Red'; Done 1 }

function Test-Game($d){ $d -and (Test-Path -LiteralPath (Join-Path $d 'projectzomboid.jar')) -and (Test-Path -LiteralPath (Join-Path $d 'jre64\bin\java.exe')) }
function Find-Game {
  $roots=@()
  foreach($k in @(@('HKCU:\Software\Valve\Steam','SteamPath'),@('HKLM:\SOFTWARE\WOW6432Node\Valve\Steam','InstallPath'),@('HKLM:\SOFTWARE\Valve\Steam','InstallPath'))){
    try{ $v=(Get-ItemProperty -LiteralPath $k[0] -ErrorAction Stop).($k[1]); if($v){ $roots+=$v.Replace('/','\') } }catch{} }
  $libs=@($roots)
  foreach($r in $roots){ $f=Join-Path $r 'steamapps\libraryfolders.vdf'
    if(Test-Path -LiteralPath $f){ foreach($m in [regex]::Matches([IO.File]::ReadAllText($f),'"path"\s+"([^"]+)"')){ $libs+=$m.Groups[1].Value.Replace('\\','\') } } }
  $good=@(); $rest=@()
  foreach($l in ($libs | Select-Object -Unique)){ $n='ProjectZomboid'; $acf=Join-Path $l 'steamapps\appmanifest_108600.acf'; $has=$false
    try{ if(Test-Path -LiteralPath $acf){ $has=$true; $m=[regex]::Match([IO.File]::ReadAllText($acf),'"installdir"\s+"([^"]+)"'); if($m.Success){ $n=$m.Groups[1].Value } } }catch{}
    try{ $d=Join-Path $l ('steamapps\common\'+$n); if(Test-Game $d){ if($has){ $good+=$d }else{ $rest+=$d } } }catch{} } # диска может не быть
  $all=$good+$rest; if($all.Count){ $all[0] } }
function Get-GameDir {
  $d=$Game.Trim('"',' ')
  if(-not $d){ $d=Find-Game }
  while(-not (Test-Game $d)){
    if($Quiet){ Stop-With "Папка игры не найдена: $d" }
    Say 'Не нашёл игру сам. В Steam: правой кнопкой по Project Zomboid, «Управление», «Просмотреть локальные файлы».' 'Yellow'
    $d=(Read-Host 'Перетащите сюда открывшуюся папку и нажмите Enter (пусто — выход)').Trim('"',' '); if(-not $d){ Done 1 } }
  (Resolve-Path -LiteralPath $d).ProviderPath.TrimEnd('\') }

# запущена ли игра ИЗ ЭТОЙ папки
function Test-Running($d){ foreach($p in Get-Process -Name 'ProjectZomboid64','java','javaw' -ErrorAction SilentlyContinue){ $x=$null; try{ $x=$p.Path }catch{}; if($x -and $x.StartsWith($d+'\',[StringComparison]::OrdinalIgnoreCase)){ return $true }; if(-not $x -and $p.ProcessName -eq 'ProjectZomboid64'){ return $true } }; $false }
function Wait-Closed($d){ while(Test-Running $d){ if($Quiet){ Stop-With 'Игра запущена. Закройте её и повторите.' }; Say 'Игра запущена. Закройте её полностью.' 'Yellow'; Read-Host 'Закрыли? Нажмите Enter' | Out-Null } }
function Test-Write($d){ $t=Join-Path $d ('pz-horde.'+[Guid]::NewGuid().ToString('N')+'.tmp'); try{ [IO.File]::WriteAllText($t,'x'); [IO.File]::Delete($t)
    foreach($f in Get-Targets $d){ $s=[IO.File]::Open($f,'Open','ReadWrite','ReadWrite'); $s.Close() }; $true }catch{ $false } }
function Request-Write($d){ if(Test-Write $d){ return }
  if($Elevated -or $Quiet){ Stop-With "Нет прав на запись в папку игры: $d" }
  Say 'Windows не даёт менять папку игры. Сейчас спросит разрешение администратора: ответьте «Да».' 'Yellow'
  try{ Start-Process powershell.exe -Verb RunAs -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$Here\pz-horde.ps1`" $Action -Game `"$d`" -Elevated" }catch{ Stop-With 'Разрешение не дали. Ничего не изменено.' }
  exit 0 }

function Read-Raw($f){ $L1.GetString([IO.File]::ReadAllBytes($f)) }
function Write-Raw($f,$s){ $t="$f.pz-horde.tmp"; [IO.File]::WriteAllBytes($t,$L1.GetBytes($s)); try{ [IO.File]::Replace($t,$f,[NullString]::Value) }finally{ if([IO.File]::Exists($t)){ [IO.File]::Delete($t) } } }
function Get-Targets($d){ @('ProjectZomboid64.json','ProjectZomboid64.site.json','ProjectZomboid64.bat','ProjectZomboid64ShowConsole.bat','ProjectZomboidOpenGLDebug64.bat') | ForEach-Object { Join-Path $d $_ } | Where-Object { Test-Path -LiteralPath $_ } }
function Remove-Line($s){ $s=[regex]::Replace($s,'\r?\n[ \t]*'+[regex]::Escape($JsonLine)+',?',''); $s=[regex]::Replace($s,[regex]::Escape($JsonLine)+',?',''); $s.Replace($BatArg,'') }
# место сразу после «[» у vmArgs верхнего уровня (в разделе windows есть свои vmArgs, их не трогаем)
function Find-VmArgs($s){ $depth=0; $i=0; $key=$null
  while($i -lt $s.Length){ $c=$s[$i]
    if($c -eq '"'){ $b=$i+1; $i++; while($i -lt $s.Length -and $s[$i] -ne '"'){ if($s[$i] -eq '\'){ $i++ }; $i++ }; if($depth -eq 1){ $key=$s.Substring($b,[Math]::Max(0,$i-$b)) } }
    elseif($c -eq '{' -or $c -eq '['){ if($depth -eq 1 -and $c -eq '[' -and $key -ceq 'vmArgs'){ return $i+1 }; $depth++ }
    elseif($c -eq '}' -or $c -eq ']'){ $depth-- }
    $i++ }
  -1 }
function Add-Line($f,$s){
  if($f -like '*.json'){ $p=Find-VmArgs $s; if($p -lt 0){ throw "не нашёл vmArgs в $(Split-Path -Leaf $f)" }
    $tail=$s.Substring($p); $m=[regex]::Match($tail,'^(\r?\n)([ \t]*)'); $nl="`r`n"; $ind="`t`t"; if($m.Success){ $nl=$m.Groups[1].Value; $ind=$m.Groups[2].Value }
    $comma=','; if($tail.TrimStart().StartsWith(']')){ $comma='' }
    $n=$s.Substring(0,$p)+$nl+$ind+$JsonLine+$comma+$tail
    $was=@(($s|ConvertFrom-Json).vmArgs).Count; $now=@(($n|ConvertFrom-Json).vmArgs); if($now.Count -ne $was+1 -or $now[0] -cne '-javaagent:pz-horde.jar'){ throw 'проверка json не прошла' }
    return $n }
  [regex]::Replace($s,'(?m)^(\s*"[^"\r\n]*java\.exe")(?=[^\r\n]*MainScreenState)','$1'+$BatArg) }

# запуск java игры на долю секунды, без самой игры: стартует ли она с патчем и подходит ли версия
function Test-Jar($d,$name){ $o=New-Object Diagnostics.ProcessStartInfo; $o.FileName=Join-Path $d 'jre64\bin\java.exe'; $o.WorkingDirectory=$d; $o.UseShellExecute=$false; $o.CreateNoWindow=$true; $o.RedirectStandardOutput=$true; $o.RedirectStandardError=$true
  $o.StandardOutputEncoding=[Text.Encoding]::UTF8; $o.Arguments="-Xmx300m -Dstdout.encoding=UTF-8 -Dhorde.test=1 -javaagent:$name -cp .;projectzomboid.jar -version"; $o.EnvironmentVariables.Remove('_JAVA_OPTIONS'); $o.EnvironmentVariables.Remove('JAVA_TOOL_OPTIONS'); $o.EnvironmentVariables.Remove('JDK_JAVA_OPTIONS')
  $p=[Diagnostics.Process]::Start($o); $e=$p.StandardError.ReadToEndAsync(); $t=$p.StandardOutput.ReadToEndAsync(); if(-not $p.WaitForExit(60000)){ $p.Kill(); return @{ok=$false;text='java не ответила за 60 с'} }
  @{ok=($p.ExitCode -eq 0);text=($t.Result+$e.Result)} }

# жёсткие ссылки на файлы из jre64\bin. Копии нельзя: java.dll загрузится дважды, и сломается поиск адреса сервера
function Test-Dll($d,$n){ $p=Join-Path $d $n; (Test-Path -LiteralPath (Join-Path $d $Note)) -or (Get-FileHash -LiteralPath $p).Hash -eq (Get-FileHash -LiteralPath (Join-Path $d "jre64\bin\$n")).Hash }
function Add-Dlls($d){ foreach($n in $Dlls){ $p=Join-Path $d $n
    if(Test-Path -LiteralPath $p){ if(-not (Test-Dll $d $n)){ throw "в папке игры уже лежит чужой $n" }; Remove-Item -LiteralPath $p -Force }
    New-Item -ItemType HardLink -Path $p -Value (Join-Path $d "jre64\bin\$n") | Out-Null } }

function Uninstall-Patch($d){ # сначала строка запуска, потом jar: без jar строка не даёт игре стартовать
  $same=$true; $n=0
  foreach($f in Get-Targets $d){ $s=Read-Raw $f; $c=Remove-Line $s; if($c -cne $s){ Write-Raw $f $c; $n++ }
    $b=$f+$Bak; if(Test-Path -LiteralPath $b){ if((Read-Raw $b) -cne $c){ $same=$false }; Remove-Item -LiteralPath $b -Force } }
  foreach($x in $Dlls){ $p=Join-Path $d $x; if((Test-Path -LiteralPath $p) -and (Test-Dll $d $x)){ $n++; Remove-Item -LiteralPath $p -Force } }
  foreach($x in $Jar,'pz-horde.new.jar',$Off,$Note){ $p=Join-Path $d $x; if(Test-Path -LiteralPath $p){ $n++; Remove-Item -LiteralPath $p -Force } }
  @{changed=$n;same=$same} }

function Install-Patch($d){
  $src=Join-Path $Here $Jar; if(-not (Test-Path -LiteralPath $src)){ Stop-With "Рядом нет $Jar. Сначала распакуйте весь архив в любую папку и запустите оттуда." }
  foreach($f in Get-Targets $d){ $x=[regex]::Match((Remove-Line (Read-Raw $f)),'-javaagent:[^"\s]+'); if($x.Success){ Stop-With "К игре уже подключён другой Java-патч ($($x.Value)). Вместе они не работают. Уберите его и повторите. Ничего не изменено." } }
  $new=Join-Path $d 'pz-horde.new.jar'; Copy-Item -LiteralPath $src -Destination $new -Force; try{ Unblock-File -LiteralPath $new }catch{}
  $offP=Join-Path $d $Off; $hid="$offP.tmp"; $wasOff=Test-Path -LiteralPath $offP; if($wasOff){ Move-Item -LiteralPath $offP $hid -Force }
  try{ $t=Test-Jar $d 'pz-horde.new.jar' }finally{ if($wasOff){ Move-Item -LiteralPath $hid $offP -Force } }
  if(-not $t.ok -or $t.text -notmatch 'патч установлен'){ Remove-Item -LiteralPath $new -Force
    if($t.text -match 'игра обновилась'){ Stop-With 'У вас другая версия игры, этот патч к ней не подходит. Нужен свежий архив. Ничего не изменено.' }
    Say $t.text; Stop-With 'Проверка не прошла. Ничего не изменено. Пришлите снимок этого окна.' }
  $old=Join-Path $d $Jar; if(Test-Path -LiteralPath $old){ Remove-Item -LiteralPath $old -Force }; Move-Item -LiteralPath $new -Destination $old
  try{ Add-Dlls $d; foreach($f in Get-Targets $d){ $s=Read-Raw $f; $c=Remove-Line $s; if($c -ceq $s){ Copy-Item -LiteralPath $f -Destination ($f+$Bak) -Force }; $a=Add-Line $f $c; if($a -cne $s){ Write-Raw $f $a } } }
  catch{ $m=$_.Exception.Message; Uninstall-Patch $d | Out-Null; Stop-With "Не получилось: $m. Всё возвращено как было." }
  [IO.File]::WriteAllText((Join-Path $d $Note),"Патч pz-horde для большой толпы зомби.`r`nНе удаляйте pz-horde.jar, java.dll и jli.dll руками: без них игра не запустится.`r`nУбрать патч: «2 Удалить патч.cmd» из архива. Если архива нет: в Steam, Свойства игры, Установленные файлы, Проверить целостность.`r`n",(New-Object Text.UTF8Encoding $true)) }

try{
  if($Action -eq 'find'){ Find-Game; exit 0 }
  $d=Get-GameDir; Say "Игра: $d"
  $json=Join-Path $d 'ProjectZomboid64.json'; if(-not (Test-Path -LiteralPath $json)){ Stop-With 'Нет файла ProjectZomboid64.json. В Steam проверьте целостность файлов игры.' }
  switch($Action){
    'install' { Wait-Closed $d; Request-Write $d; Say 'Проверяю, подходит ли патч...'; Install-Patch $d; Say 'Готово: патч установлен. Запускайте игру как обычно, через Steam.' 'Green'
      if(Test-Path -LiteralPath (Join-Path $d $Off)){ Say 'Но патч сейчас выключен. Включить: «3 Включить или выключить.cmd».' 'Yellow' }
      Say 'Работает ли патч, видно в файле Zomboid\pz-horde.log в папке пользователя: там будет строка «патч установлен».' }
    'uninstall' { Wait-Closed $d; Request-Write $d; $r=Uninstall-Patch $d; if(-not $r.changed){ Say 'Патч не стоит, убирать нечего.' 'Green' } elseif($r.same){ Say 'Готово: патч удалён, файлы игры такие же, как до установки.' 'Green' } else { Say 'Готово: патч удалён. Файл запуска менялся после установки (Steam или вы), эти изменения сохранены.' 'Green' } }
    'toggle' { if(-not (Read-Raw $json).Contains($JsonLine)){ Stop-With 'Патч не установлен. Если он был, его снял Steam при обновлении: запустите «1 Установить патч.cmd».' }
      Request-Write $d; $p=Join-Path $d $Off
      if(Test-Path -LiteralPath $p){ Remove-Item -LiteralPath $p -Force; Say 'Патч ВКЛЮЧЁН.' 'Green' } else { [IO.File]::WriteAllText($p,''); Say 'Патч ВЫКЛЮЧЕН.' 'Yellow' }
      if(Test-Running $d){ Say 'Игра запущена: изменится через пару секунд. Если патч был выключен ещё до запуска игры, перезапустите её.' } }
    default { Stop-With "Не знаю действия $Action" } }
  Done 0
}catch{ Stop-With "Ошибка: $($_.Exception.Message)" }
