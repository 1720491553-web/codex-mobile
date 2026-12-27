Option Explicit
' Start the cross-LAN remote tunnel supervisor (single instance).
' Uses Windows built-in OpenSSH + Serveo free tunnel; no public IP or account needed.
Dim fso, sh, base, ps1, wmi, procs, p, running, psExe
Set fso = CreateObject("Scripting.FileSystemObject")
Set sh = CreateObject("WScript.Shell")
base = fso.GetParentFolderName(WScript.ScriptFullName)
ps1 = base & "\remote-tunnel.ps1"
If Not fso.FileExists(ps1) Then WScript.Quit 0
running = False
On Error Resume Next
Set wmi = GetObject("winmgmts:\\.\root\cimv2")
Set procs = wmi.ExecQuery("SELECT ProcessId,CommandLine FROM Win32_Process WHERE Name='powershell.exe' OR Name='pwsh.exe'")
For Each p In procs
  If Not IsNull(p.CommandLine) Then
    If InStr(LCase(p.CommandLine), LCase(ps1)) > 0 Then running = True
  End If
Next
On Error GoTo 0
If running Then WScript.Quit 0
psExe = sh.ExpandEnvironmentStrings("%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe")
sh.CurrentDirectory = base
sh.Run """" & psExe & """ -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File """ & ps1 & """", 0, False