package io.github.bittahbandit1.turbulence;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.*;

/**
 * Recompiles the user's own main.dol and _Main.rel on the device. The APK
 * ships only generic tools (DolRecomp with its LLVM backend, Clang, LLD) and
 * the open-source runtime glue; no Sonic Riders code. The finished module is
 * cached in app-private storage and reused while the disc and tools match.
 */
final class GameCompiler {
 interface Progress {void update(String message);}
 private static final String TARGET="aarch64-unknown-linux-android26";
 private static final String REL_BASE="0x803FBD00",REL_BSS="0x805FB080";
 private final File tools,nativeDir,cache,log;
 private final String toolchainId;
 private volatile boolean canceled;
 private final Set<Process> processes=ConcurrentHashMap.newKeySet();
 GameCompiler(File tools,File nativeDir,File cache,File log,String id){this.tools=tools;this.nativeDir=nativeDir;this.cache=cache;this.log=log;toolchainId=id;}
 void cancel(){canceled=true;for(Process process:processes)process.destroyForcibly();}
 private void check()throws IOException{if(canceled||Thread.currentThread().isInterrupted())throw new IOException("Game preparation canceled");}

 static String hash(File file)throws Exception{
  MessageDigest digest=MessageDigest.getInstance("SHA-256");
  try(InputStream in=new FileInputStream(file)){byte[] block=new byte[65536];int n;while((n=in.read(block))!=-1)digest.update(block,0,n);}
  StringBuilder value=new StringBuilder();for(byte b:digest.digest())value.append(String.format(Locale.ROOT,"%02x",b&255));return value.toString();
 }
 static void delete(File path)throws IOException{
  if(!path.exists())return;
  if(path.isDirectory()){File[] children=path.listFiles();if(children==null)throw new IOException("Cannot list "+path);for(File child:children)delete(child);}
  if(!path.delete())throw new IOException("Cannot remove temporary build file "+path);
 }
 static void install(InputStream input,File destination)throws Exception{
  File stage=new File(destination.getParentFile(),"compiler-install-"+UUID.randomUUID());
  if(!stage.mkdirs())throw new IOException("Cannot create compiler directory");
  try{
   long total=0;int files=0;
   try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(input))){ZipEntry entry;byte[] buffer=new byte[65536];
    while((entry=zip.getNextEntry())!=null){
     String name=entry.getName();if(name.startsWith("/")||name.contains("\\")||Arrays.asList(name.split("/")).contains(".."))throw new IOException("Invalid compiler archive path");
     if(++files>20000)throw new IOException("Too many compiler files");
     File output=new File(stage,name);if(entry.isDirectory()){output.mkdirs();continue;}output.getParentFile().mkdirs();
     try(OutputStream out=new FileOutputStream(output)){int n;while((n=zip.read(buffer))!=-1){total+=n;if(total>512L*1024*1024)throw new IOException("Compiler archive exceeds size limit");out.write(buffer,0,n);}}
    }
   }
   Files.write(new File(stage,"installed").toPath(),new byte[]{1});
   if(destination.exists())delete(destination);
   Files.move(stage.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE);
  }finally{if(stage.exists())delete(stage);}
 }

 private void command(List<String> args,File directory,Map<String,String> extra)throws Exception{
  check();
  try(FileWriter header=new FileWriter(log,true)){header.write("\n$ "+String.join(" ",args.size()>12?args.subList(0,12):args)+(args.size()>12?" …":"")+"\n");}
  ProcessBuilder builder=new ProcessBuilder(args);builder.directory(directory);builder.redirectErrorStream(true);builder.redirectOutput(ProcessBuilder.Redirect.appendTo(log));
  Map<String,String> env=builder.environment();env.put("LD_LIBRARY_PATH",nativeDir.getAbsolutePath());env.put("TMPDIR",log.getParentFile().getAbsolutePath());env.put("LC_ALL","C");env.remove("LD_PRELOAD");
  if(extra!=null)env.putAll(extra);
  Process process=builder.start();processes.add(process);
  try{while(!process.waitFor(200,TimeUnit.MILLISECONDS))check();check();if(process.exitValue()!=0)throw new IOException("Compiler command failed ("+process.exitValue()+"). Open the preparation log for details.");}
  finally{processes.remove(process);if(process.isAlive())process.destroyForcibly();}
 }
 private static int jobs(){return Math.max(2,Math.min(8,Runtime.getRuntime().availableProcessors()));}

 /** DolRecomp settings that give the locked 60 FPS build (see scripts/mobile_common.py). */
 private Map<String,String> recompilerEnvironment(){
  Map<String,String> env=new HashMap<>();
  env.put("DOLRECOMP_LLVM_TARGET",TARGET);
  env.put("DOLRECOMP_LLVM_FUNCTION_CHUNKS","1");
  env.put("DOLRECOMP_LLVM_FUNCTION_CHUNK_MAX","4096");
  env.put("DOLRECOMP_LLVM_CHUNK_INSTRUCTIONS","128");
  env.put("DOLRECOMP_LLVM_CACHE","off");
  env.put("DOLRECOMP_LLVM_GAME_SEMANTICS","1");
  env.put("DOLRECOMP_REL_BSS",REL_BSS);
  return env;
 }
 private List<String> recompile(File input,File output,boolean rel){
  List<String> args=new ArrayList<>(Arrays.asList(new File(nativeDir,"libturbulence-dolrecomp.so").getAbsolutePath(),"-j"+jobs(),
   "--backend=llvm","--targets","aarch64","--cpu","gekko","--gamecube","--state-in-memory"));
  if(rel){args.add("--rel-base");args.add(REL_BASE);}
  args.add(input.getAbsolutePath());args.add(output.getAbsolutePath());
  return args;
 }
 private List<String> compileArgs(){
  File module=new File(tools,"module");
  return new ArrayList<>(Arrays.asList(new File(nativeDir,"libturbulence-clang.so").getAbsolutePath(),"--driver-mode=gcc","--target=aarch64-linux-android26",
   "--sysroot="+new File(tools,"sysroot"),"-resource-dir",new File(tools,"clang").getAbsolutePath(),"-fintegrated-cc1","-std=c11","-O2","-fPIC",
   "-fvisibility=hidden","-ffunction-sections","-fdata-sections","-femulated-tls","-ffp-contract=off","-fno-fast-math","-D_GNU_SOURCE",
   "-DDOLRECOMP_CPU_HEADER=\"core/cpu.h\"","-DMODULE_GAME_ID=\"GXEE8P\"",
   "-I"+new File(module,"GXRuntime/include"),"-I"+new File(module,"abi")));
 }
 private static List<File> objects(File generated)throws IOException{
  List<File> result=new ArrayList<>();
  for(String line:Files.readAllLines(new File(generated,"generated.c").toPath())){
   if(!line.startsWith("// object: "))continue;
   File object=new File(generated,line.substring("// object: ".length()).trim());
   if(!object.isFile())throw new IOException("Recompiler object missing: "+object.getName());
   result.add(object);
  }
  if(result.isEmpty())throw new IOException("Recompiler produced no objects");
  return result;
 }

 File prepare(File dol,File rel,Progress progress)throws Exception{
  check();
  cache.mkdirs();log.getParentFile().mkdirs();
  Files.write(log.toPath(),("Turbulence on-device compilation\nToolchain: "+toolchainId+"\nCPUs: "+Runtime.getRuntime().availableProcessors()+"\n").getBytes("UTF-8"));
  String discHash=hash(dol)+"-"+hash(rel);String key=discHash.substring(0,16)+"-"+discHash.substring(65,81)+"-"+toolchainId.substring(0,16);
  File destination=new File(cache,key),module=new File(destination,"module.so"),receipt=new File(destination,"ready.txt");
  if(module.isFile()&&receipt.isFile()){
   List<String> rows=Files.readAllLines(receipt.toPath());
   if(rows.size()==3&&rows.get(0).equals(discHash)&&rows.get(1).equals(toolchainId)&&rows.get(2).equals(hash(module))){check();progress.update("Using previously compiled game");return module;}
  }
  // Only one compiled game is kept; drop stale modules and unfinished builds.
  File[] old=cache.listFiles();if(old!=null)for(File stale:old)delete(stale);
  File stage=new File(cache,"build-"+UUID.randomUUID());if(!stage.mkdir())throw new IOException("Cannot create game build folder");
  ExecutorService workers=Executors.newFixedThreadPool(Math.min(4,jobs()));
  long started=System.nanoTime();
  try{
   File input=new File(stage,"input");input.mkdir();
   File mainDol=new File(input,"main.dol"),mainRel=new File(input,"_Main.rel");
   Files.copy(dol.toPath(),mainDol.toPath());Files.copy(rel.toPath(),mainRel.toPath());

   // Both compiles analyze both modules (DOLRECOMP_LLVM_PEER) so the REL's
   // calls into main.dol become direct native calls.
   progress.update("Recompiling main.dol from your disc (step 1 of 4)…");
   Map<String,String> env=recompilerEnvironment();
   env.put("DOLRECOMP_LLVM_PEER",mainRel.getAbsolutePath());env.put("DOLRECOMP_LLVM_PEER_REL_BASE",REL_BASE);
   command(recompile(mainDol,new File(stage,"dol"),false),stage,env);
   progress.update("Recompiling the race code (_Main.rel, step 2 of 4)…");
   env=recompilerEnvironment();env.put("DOLRECOMP_LLVM_PEER",mainDol.getAbsolutePath());
   command(recompile(mainRel,new File(stage,"rel"),true),stage,env);
   File dolGenerated=new File(stage,"dol/generated"),relGenerated=new File(stage,"rel/generated");

   progress.update("Writing module tables…");
   File tables=new File(stage,"module_tables.inc");ModuleTables.write(dolGenerated,mainDol,relGenerated,tables);

   File module_=new File(tools,"module"),core=new File(module_,"GXRuntime/src/core");
   List<File[]> units=new ArrayList<>();// {source,includeDirectory}
   for(String name:new String[]{"cpu.c","cpu_exception.c","cpu_interpreter.c","cpu_interpreter_table.c","cpu_interpreter_float.c","cpu_interpreter_integer.c"})units.add(new File[]{new File(core,name),dolGenerated});
   units.add(new File[]{new File(module_,"module_export.c"),dolGenerated});
   units.add(new File[]{new File(module_,"rel_dispatch.c"),relGenerated});
   List<File> glue=new ArrayList<>();List<Future<?>> tasks=new ArrayList<>();AtomicInteger completed=new AtomicInteger();
   progress.update("Compiling runtime glue (step 3 of 4)…");
   for(int i=0;i<units.size();i++){
    File source=units.get(i)[0],include=units.get(i)[1],object=new File(stage,"glue-"+i+".o");glue.add(object);
    final boolean export=source.getName().equals("module_export.c");
    tasks.add(workers.submit(()->{try{
     List<String> args=compileArgs();if(export)args.add("-DMODULE_HAVE_REL=1");
     args.add("-I"+include);args.add("-I"+stage);args.add("-c");args.add(source.getAbsolutePath());args.add("-o");args.add(object.getAbsolutePath());
     command(args,stage,null);progress.update("Compiling runtime glue: "+completed.incrementAndGet()+" / "+units.size());
    }catch(Exception error){throw new CompletionException(error);}}));
   }
   try{for(Future<?> task:tasks)task.get();}catch(ExecutionException error){cancel();Throwable cause=error.getCause();if(cause instanceof CompletionException&&cause.getCause()!=null)cause=cause.getCause();throw new IOException(cause.getMessage(),cause);}

   check();progress.update("Linking your native game module (step 4 of 4)…");
   File linked=new File(stage,"module.so"),libs=new File(tools,"sysroot/usr/lib/aarch64-linux-android/26");
   List<String> inputs=new ArrayList<>();
   inputs.add(new File(libs,"crtbegin_so.o").getAbsolutePath());
   for(File object:glue)inputs.add(object.getAbsolutePath());
   for(File object:objects(dolGenerated))inputs.add(object.getAbsolutePath());
   for(File object:objects(relGenerated))inputs.add(object.getAbsolutePath());
   inputs.add("-L"+libs);inputs.add("-lc");inputs.add("-lm");inputs.add("-ldl");
   inputs.add(new File(tools,"builtins.a").getAbsolutePath());inputs.add(new File(libs,"crtend_so.o").getAbsolutePath());
   File response=new File(stage,"link.rsp");StringBuilder rsp=new StringBuilder();
   for(String arg:inputs)rsp.append('"').append(arg.replace("\\","\\\\").replace("\"","\\\"")).append("\"\n");
   Files.write(response.toPath(),rsp.toString().getBytes("UTF-8"));
   command(Arrays.asList(new File(nativeDir,"libturbulence-lld.so").getAbsolutePath(),"-flavor","gnu","-shared","-soname","turbulence_game.so",
    "--no-undefined","--gc-sections","--strip-all","-z","relro","-z","now","-z","max-page-size=16384",
    "--version-script="+new File(module_,"module.exports"),"-o",linked.getAbsolutePath(),"@"+response.getAbsolutePath()),stage,null);
   check();
   if(!linked.setReadOnly())throw new IOException("Cannot protect the compiled module");
   Files.write(new File(stage,"ready.txt").toPath(),Arrays.asList(discHash,toolchainId,hash(linked)));
   try(FileWriter tail=new FileWriter(log,true)){tail.write(String.format(Locale.ROOT,"\nPrepared in %.1f minutes\n",(System.nanoTime()-started)/60e9));}
   // Keep only the finished module and receipt; generated code is not kept.
   for(File child:Objects.requireNonNull(stage.listFiles()))if(!child.getName().equals("module.so")&&!child.getName().equals("ready.txt"))delete(child);
   check();if(destination.exists())delete(destination);Files.move(stage.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE);
   progress.update("Game preparation complete");return module;
  }finally{workers.shutdownNow();for(Process process:processes)process.destroyForcibly();workers.awaitTermination(10,TimeUnit.SECONDS);if(stage.exists())delete(stage);}
 }
}
