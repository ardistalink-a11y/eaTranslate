' Silent launcher for eaTranslate (runs pythonw without a console window)
Set objShell = CreateObject("WScript.Shell")
Set objFSO = CreateObject("Scripting.FileSystemObject")

strDir = objFSO.GetParentFolderName(WScript.ScriptFullName)
strScript = objFSO.BuildPath(strDir, "ea_translate.py")

' Window style 1 (Normal) keeps GUI windows visible while pythonw shows no console.
objShell.CurrentDirectory = strDir
objShell.Run "pythonw """ & strScript & """", 1, False
