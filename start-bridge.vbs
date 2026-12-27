Option Explicit
' Codex Mobile bridge launcher: starts server.js hidden if it is not running.
' Usage: wscript start-bridge.vbs [open]
Dim fso, sh, node, script, base, wmi, procs, p, running, i, candidates, arg
Set fso = CreateObject("Scripting.FileSystemObject")
Set sh = CreateObject("WScript.Shell")
base = fso.GetParentFolderName(WScript.ScriptFullName)
script = base & "\server.js"
running = False
On Error Resume Next
Set wmi = GetObject("winmgmts:\\.\root\cimv2")
Set procs = wmi.ExecQuery("SELECT ProcessId,CommandLine FROM Win32_Process WHERE Name='node.exe'")
For Each p In procs
  If Not IsNull(p.CommandLine) Then
    If InStr(LCase(p.CommandLine), LCase(script)) > 0 Then running = True
  End If
Next
On Error GoTo 0
If Not running Then
  candidates = Array( _
    sh.ExpandEnvironmentStrings("%LOCALAPPDATA%\Programs\nodejs\node.exe"), _
    "C:\Program Files\nodejs\node.exe")
  node = "node.exe"
  For i = 0 To UBound(candidates)
    If fso.FileExists(candidates(i)) Then
      node = candidates(i)
      Exit For
    End If
  Next
  sh.CurrentDirectory = base
  sh.Run """" & node & """ """ & script & """", 0, False
  WScript.Sleep 1800
End If
' Remote access is opt-in. Run start-remote.vbs separately if required.
If WScript.Arguments.Count > 0 Then
  If LCase(WScript.Arguments(0)) = "open" Then
    WScript.Sleep 800
    sh.Run "http://127.0.0.1:8787/pair"
  End If
End If