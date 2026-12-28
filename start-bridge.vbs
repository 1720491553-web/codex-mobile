Option Explicit
' Compatibility shortcut: use the same checked, visible launcher as the Skill.
Dim sh, fso, base, script
Set fso = CreateObject("Scripting.FileSystemObject")
Set sh = CreateObject("WScript.Shell")
base = fso.GetParentFolderName(WScript.ScriptFullName)
script = fso.BuildPath(base, "skills\codex-mobile\start.cmd")
If Not fso.FileExists(script) Then
  MsgBox "Use start.cmd from the complete Windows package.", 48, "Codex Remote"
  WScript.Quit 1
End If
sh.Run """" & script & """", 1, False
