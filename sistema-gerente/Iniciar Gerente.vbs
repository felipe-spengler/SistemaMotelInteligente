Set fso = CreateObject("Scripting.FileSystemObject")
baseDir = fso.GetParentFolderName(WScript.ScriptFullName)
args = ""
If WScript.Arguments.Count > 0 Then
    If WScript.Arguments(0) = "--minimized" Then
        args = " -Minimized"
    End If
End If

Set shell = CreateObject("WScript.Shell")
cmd = "powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File """ & baseDir & "\tray-app.ps1""" & args
shell.Run cmd, 0, False
