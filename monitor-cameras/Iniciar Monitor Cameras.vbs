Set WshShell = CreateObject("WScript.Shell")
Set fso = CreateObject("Scripting.FileSystemObject")
scriptDir = fso.GetParentFolderName(WScript.ScriptFullName)
ps1Path = scriptDir & "\tray-cameras.ps1"

extraArgs = ""
If WScript.Arguments.Count > 0 Then
    If LCase(WScript.Arguments(0)) = "--minimized" Or LCase(WScript.Arguments(0)) = "-minimized" Then
        extraArgs = " -Minimized"
    End If
End If

cmd = "powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File """ & ps1Path & """" & extraArgs
WshShell.Run cmd, 0, False
