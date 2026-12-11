using System;
using System.IO;
using UnityEditor;
using UnityEditor.Build;
using UnityEditor.Build.Reporting;
using UnityEngine;

// Invoked by GameCI with -executeMethod MeowWindowsBuild.Build.
public static class MeowWindowsBuild
{
    private const string StartupScene = "Assets/Scenes/SampleScene.unity";

    [Serializable]
    private sealed class BuildInfo
    {
        public string editorVersion;
        public string clientVersion;
        public string commit;
        public string target;
        public string backend;
        public string scene;
        public string result;
        public string executable;
        public int errors;
        public int warnings;
        public double seconds;
        public string bytes;
    }

    public static void Build()
    {
        string output = ReadArgument("-customBuildPath");
        if (string.IsNullOrEmpty(output) || Path.GetExtension(output) != ".exe")
            throw new BuildFailedException("Pass -customBuildPath with the full Windows .exe path.");
        if (Application.unityVersion != "2022.3.27f1")
            throw new BuildFailedException("This project requires Unity 2022.3.27f1.");
        if (!File.Exists(StartupScene))
            throw new BuildFailedException("The original startup scene is missing: " + StartupScene);
        if (PlayerSettings.bundleVersion != "1.2.7")
            throw new BuildFailedException("Keep the original client protocol version 1.2.7.");

        ScriptingImplementation backend = PlayerSettings.GetScriptingBackend(BuildTargetGroup.Standalone);
        if (backend != ScriptingImplementation.IL2CPP)
            throw new BuildFailedException("The Windows build must keep the original IL2CPP backend.");

        string outputDirectory = Path.GetDirectoryName(Path.GetFullPath(output));
        Directory.CreateDirectory(outputDirectory);
        // Both original build-scene entries are disabled, and Assets/hs.unity is absent.
        // Select the existing scene explicitly without changing the original scene list.
        BuildReport report = BuildPipeline.BuildPlayer(new BuildPlayerOptions
        {
            scenes = new[] { StartupScene },
            locationPathName = output,
            target = BuildTarget.StandaloneWindows64,
            options = BuildOptions.StrictMode | BuildOptions.CompressWithLz4HC
        });
        BuildSummary summary = report.summary;
        var info = new BuildInfo
        {
            editorVersion = Application.unityVersion,
            clientVersion = PlayerSettings.bundleVersion,
            commit = Environment.GetEnvironmentVariable("GITHUB_SHA") ?? "local",
            target = summary.platform.ToString(),
            backend = backend.ToString(),
            scene = StartupScene,
            result = summary.result.ToString(),
            executable = Path.GetFileName(output),
            errors = (int)summary.totalErrors,
            warnings = (int)summary.totalWarnings,
            seconds = summary.totalTime.TotalSeconds,
            bytes = summary.totalSize.ToString()
        };
        File.WriteAllText(Path.Combine(outputDirectory, "build-info.json"), JsonUtility.ToJson(info, true));
        if (summary.result != BuildResult.Succeeded || summary.totalErrors != 0 || !File.Exists(output))
            throw new BuildFailedException("Windows build failed: " + summary.result + ", errors: " + summary.totalErrors);
        Debug.Log("Windows build succeeded: " + output);
    }

    private static string ReadArgument(string name)
    {
        string[] arguments = Environment.GetCommandLineArgs();
        for (int index = 0; index < arguments.Length - 1; index++)
            if (arguments[index] == name)
                return arguments[index + 1];
        return null;
    }
}
