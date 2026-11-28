using System.Diagnostics;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

const long FileLimit = 512L * 1024 * 1024;
const int TextLimit = 64 * 1024;
string? response = null;
try
{
    var options = new Dictionary<string, string>();
    if (args.Length != 8) throw new IOException("Expected --request --response --input --output");
    for (int i=0; i<args.Length; i+=2) options.Add(args[i],args[i+1]);
    response=options["--response"];
    string input=options["--input"], output=options["--output"];
    var requestPath=options["--request"];
    if (new FileInfo(requestPath).Length>256*1024) throw new IOException("Oversized request");
    using var request=JsonDocument.Parse(File.ReadAllText(requestPath,Encoding.UTF8));
    var req=request.RootElement;
    if (req.GetProperty("schemaVersion").GetInt32()!=1) throw new IOException("Protocol version");
    string operation=req.GetProperty("operation").GetString()!, text=req.GetProperty("text").GetString()!;
    string source=req.GetProperty("source").GetString()!, target=req.GetProperty("target").GetString()!;
    if (Encoding.UTF8.GetByteCount(text)>TextLimit)throw new IOException("Text too large");
    foreach (string code in new[]{source,target})
        if (code.Length>0 && !Regex.IsMatch(code,@"^(?:[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8}){0,6}|[xX](?:-[A-Za-z0-9]{1,8}){1,6})$"))
            throw new IOException("Invalid language code");
    var root=AppContext.BaseDirectory;
    string result; bool isFile=false;
    string config=Path.Combine(root,"cli-profile.json");
    if (File.Exists(config))
    {
        if(new FileInfo(config).Length>256*1024)throw new IOException("Oversized CLI profile");
        using var profile=JsonDocument.Parse(File.ReadAllText(config,Encoding.UTF8));
        var op=profile.RootElement.GetProperty("operations").GetProperty(operation);
        string executable=Inside(root,op.GetProperty("executable").GetString()!);
        if(!File.Exists(executable)||!executable.EndsWith(".exe",StringComparison.OrdinalIgnoreCase))throw new IOException("CLI executable missing");
        string mode=op.GetProperty("result").GetString()!;
        if(mode is not ("stdout" or "file" or "textfile"))throw new IOException("Unsupported CLI result mode");
        string work=Path.GetDirectoryName(response)!;
        string cliOutput=Path.Combine(work,"cli-output");
        string suffix=op.TryGetProperty("outputSuffix",out var suff)?suff.GetString()!:"";
        if(suffix.Length>0&&!Regex.IsMatch(suffix,@"^\.[a-zA-Z0-9]{1,12}$"))throw new IOException("Invalid output suffix");
        string actual=cliOutput+suffix;
        string stdinPath=Path.Combine(work,"cli-input.txt");
        File.WriteAllText(stdinPath,text,new UTF8Encoding(false));
        string Map(string name,string value)
        {
            if(op.TryGetProperty(name,out var map)&&map.TryGetProperty(value,out var mapped))
            {
                var v=mapped.GetString()!;
                if(v.Length>80||!Regex.IsMatch(v,@"^[A-Za-z0-9_+.\-]+$"))throw new IOException("Invalid mapped language");
                return v;
            }
            return value;
        }
        var values=new Dictionary<string,string>{
            ["input"]=input,["output"]=cliOutput,["textFile"]=stdinPath,["root"]=root.TrimEnd(Path.DirectorySeparatorChar),
            ["source"]=source,["target"]=target,["sourceMapped"]=Map("sourceMap",source),["targetMapped"]=Map("targetMap",target)
        };
        var start=new ProcessStartInfo(executable){UseShellExecute=false,WorkingDirectory=root,CreateNoWindow=true,
            RedirectStandardInput=true,RedirectStandardOutput=true,RedirectStandardError=true,
            StandardInputEncoding=new UTF8Encoding(false),StandardOutputEncoding=Encoding.UTF8,StandardErrorEncoding=Encoding.UTF8};
        foreach(var arg in op.GetProperty("args").EnumerateArray())
        {
            string template=arg.GetString()!;
            string value=Regex.Replace(template,@"\{([A-Za-z]+)\}",m=>values.TryGetValue(m.Groups[1].Value,out var v)?v:throw new IOException("Unknown CLI argument placeholder"));
            start.ArgumentList.Add(value);
        }
        using var proc=Process.Start(start)??throw new IOException("Cannot start CLI");
        try
        {
            var stdout=ReadBounded(proc.StandardOutput,mode=="stdout"?TextLimit:256*1024);
            var stderr=ReadBounded(proc.StandardError,256*1024);
            using var deadline=new CancellationTokenSource(TimeSpan.FromMinutes(9));
            if(op.TryGetProperty("stdin",out var useStdin)&&useStdin.GetBoolean())await proc.StandardInput.WriteAsync(text);
            proc.StandardInput.Close();
            var all=Task.WhenAll(stdout,stderr,proc.WaitForExitAsync(deadline.Token));
            var first=await Task.WhenAny(all,Task.Delay(TimeSpan.FromMinutes(9),deadline.Token));
            if(first!=all)throw new TimeoutException("CLI timed out");
            await all;
            if(proc.ExitCode!=0)throw new IOException("CLI failed ("+proc.ExitCode+"): "+stderr.Result[..Math.Min(stderr.Result.Length,1024)]);
            if(mode=="stdout"){result=stdout.Result; if(output.Length>0)throw new IOException("Expected text output");}
            else
            {
                if(!File.Exists(actual)||new FileInfo(actual).Length<=0||new FileInfo(actual).Length>FileLimit)throw new IOException("CLI output file invalid");
                if(mode=="textfile")
                {
                    if(new FileInfo(actual).Length>TextLimit||output.Length>0)throw new IOException("Text file output too large or wrong mode");
                    result=File.ReadAllText(actual,Encoding.UTF8);
                }
                else
                {
                    if(output.Length==0)throw new IOException("Output path missing");
                    File.Move(actual,output);
                    result="Offline CLI output written";isFile=true;
                }
            }
        }
        catch { if(!proc.HasExited)proc.Kill(entireProcessTree:true);throw; }
    }
    else
    {
        switch(operation)
        {
            case "latin-glossary":
                if(source!="la"||target!="en")throw new IOException("Unsupported glossary direction");
                result=text.Trim().ToLowerInvariant() switch{"salve"=>"hello","aqua"=>"water","amicus"=>"friend","vita"=>"life",_=>"Not in the example glossary"};
                break;
            case "inspect-file":
                long bytes=new FileInfo(input).Length;if(bytes>FileLimit)throw new IOException("Input too large");
                result=bytes+" bytes";break;
            case "save-text":
                File.WriteAllText(output,text,new UTF8Encoding(false));result="Text file written";isFile=true;break;
            default:throw new IOException("Unknown example operation");
        }
    }
    if(Encoding.UTF8.GetByteCount(result)>TextLimit)throw new IOException("Text response too large");
    File.WriteAllText(response,JsonSerializer.Serialize(new{schemaVersion=1,ok=true,text=result,file=isFile}),new UTF8Encoding(false));
    return 0;
}
catch(Exception e)
{
    if(response!=null)
    {
        string message=e.Message[..Math.Min(e.Message.Length,1024)];
        File.WriteAllText(response,JsonSerializer.Serialize(new{schemaVersion=1,ok=false,error=message}),new UTF8Encoding(false));
        return 0;
    }
    return 1;
}
static string Inside(string root,string name)
{
    var full=Path.GetFullPath(Path.Combine(root,name));
    var prefix=Path.GetFullPath(root).TrimEnd(Path.DirectorySeparatorChar)+Path.DirectorySeparatorChar;
    if(!full.StartsWith(prefix,StringComparison.OrdinalIgnoreCase))throw new IOException("CLI entrypoint outside provider");
    return full;
}
static async Task<string> ReadBounded(StreamReader reader,int limit)
{
    var text=new StringBuilder();
    var buffer=new char[4096];
    int n;
    while((n=await reader.ReadAsync(buffer))>0)
    {
        if(text.Length+n>limit)throw new IOException("CLI stream exceeds bound");
        text.Append(buffer,0,n);
    }
    var result=text.ToString();
    if(Encoding.UTF8.GetByteCount(result)>limit)throw new IOException("CLI UTF-8 stream exceeds bound");
    return result;
}
