package io.github.bittahbandit1.turbulence;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.*;

/**
 * On-device port of module-template/gen_module_tables.py: the chassis
 * coverage, SMC, chunk and REL tables for this user's DolRecomp output.
 * Keep the two in step; the builder APK has no Python.
 */
final class ModuleTables {
 private static final long FNV_OFFSET=0xCBF29CE484222325L,FNV_PRIME=0x100000001B3L;
 private static final Pattern GUARD=Pattern.compile("address >= (0x[0-9A-Fa-f]+)u && address < (0x[0-9A-Fa-f]+)u");
 private static final Pattern OFFSET=Pattern.compile("u32\\s+offset\\s*=\\s*address\\s*-\\s*(0x[0-9A-Fa-f]+)u\\s*;\\s*if\\s*\\(\\s*offset\\s*<\\s*(0x[0-9A-Fa-f]+)u");
 private static final Pattern FUNC=Pattern.compile("void func_([0-9A-Fa-f]{8})\\(CPUState\\* ctx\\);");
 private static final Pattern SMC=Pattern.compile("^(0x[0-9A-Fa-f]+)-(0x[0-9A-Fa-f]+)");

 private static long hex(String text){return Long.parseLong(text.substring(2),16);}
 private static long be32(byte[] data,long offset)throws IOException{
  if(offset<0||offset+4>data.length)throw new IOException("Truncated executable header");
  int o=(int)offset;return ((data[o]&255L)<<24)|((data[o+1]&255L)<<16)|((data[o+2]&255L)<<8)|(data[o+3]&255L);
 }
 private static long fnv(byte[] data,long start,long length){
  long hash=FNV_OFFSET;for(long i=0;i<length;i++)hash=(hash^(data[(int)(start+i)]&255L))*FNV_PRIME;return hash;
 }
 private static String text(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),"UTF-8");}

 /** Sorted unique code ranges and sorted func_ entry addresses from a generated.h. */
 private static final class Coverage {final List<long[]> code=new ArrayList<>();final List<Long> funcs=new ArrayList<>();}
 private static Coverage coverage(File header)throws IOException{
  String source=text(header);TreeMap<Long,TreeSet<Long>> ranges=new TreeMap<>();
  Matcher m=GUARD.matcher(source);
  while(m.find())ranges.computeIfAbsent(hex(m.group(1)),k->new TreeSet<>()).add(hex(m.group(2)));
  m=OFFSET.matcher(source);
  while(m.find()){long start=hex(m.group(1));ranges.computeIfAbsent(start,k->new TreeSet<>()).add(start+hex(m.group(2)));}
  Coverage result=new Coverage();
  for(Map.Entry<Long,TreeSet<Long>> e:ranges.entrySet())for(long end:e.getValue())result.code.add(new long[]{e.getKey(),end});
  TreeSet<Long> funcs=new TreeSet<>();m=FUNC.matcher(source);while(m.find())funcs.add(Long.parseLong(m.group(1),16));
  result.funcs.addAll(funcs);
  return result;
 }
 private static List<long[]> chunks(Coverage coverage)throws IOException{
  List<long[]> result=new ArrayList<>();
  for(int i=0;i<coverage.funcs.size();i++){
   long address=coverage.funcs.get(i);long[] containing=null;
   for(long[] range:coverage.code)if(range[0]<=address&&address<range[1]){containing=range;break;}
   if(containing==null)throw new IOException(String.format(Locale.ROOT,"func_%08X outside all code ranges",address));
   long end=containing[1];
   if(i+1<coverage.funcs.size()){long next=coverage.funcs.get(i+1);if(containing[0]<=next&&next<containing[1])end=next;}
   result.add(new long[]{address,end});
  }
  return result;
 }
 private static List<long[]> smc(File file)throws IOException{
  List<long[]> result=new ArrayList<>();if(!file.isFile())return result;
  for(String line:Files.readAllLines(file.toPath())){Matcher m=SMC.matcher(line.trim());if(m.find())result.add(new long[]{hex(m.group(1)),hex(m.group(2))+4});}
  return result;
 }
 private static final Comparator<long[]> BY_RANGE=(a,b)->a[0]!=b[0]?Long.compare(a[0],b[0]):Long.compare(a[1],b[1]);

 private static long dolHash(byte[] dol,long start,long end)throws IOException{
  for(int i=0;i<18;i++){
   long file=be32(dol,i*4),address=be32(dol,0x48+i*4),size=be32(dol,0x90+i*4);
   if(file!=0&&address!=0&&size!=0&&address<=start&&end<=address+size){
    long lo=file+(start-address);if(lo+(end-start)>dol.length)throw new IOException("DOL section outside file");
    return fnv(dol,lo,end-start);
   }
  }
  throw new IOException(String.format(Locale.ROOT,"range [0x%08X,0x%08X) not inside one DOL section",start,end));
 }

 static void write(File dolGenerated,File dol,File relGenerated,File output)throws IOException{
  Coverage main=coverage(new File(dolGenerated,"generated.h"));
  if(main.code.isEmpty()||main.funcs.isEmpty())throw new IOException("Recompiler produced no executable coverage");
  List<long[]> chunkRanges=chunks(main);
  List<long[]> smcRanges=smc(new File(dolGenerated,"generated_smc.txt"));
  byte[] dolBytes=Files.readAllBytes(dol.toPath());
  List<long[]> entries=new ArrayList<>();// {start,end,hash}
  for(long[] r:chunkRanges)entries.add(new long[]{r[0],r[1],dolHash(dolBytes,r[0],r[1])});
  List<long[]> codeRanges=new ArrayList<>(main.code);

  // REL (Turbulence): layout from the relocated image, as in load_rel_image().
  Coverage rel=coverage(new File(relGenerated,"generated.h"));
  if(rel.code.isEmpty()||rel.funcs.isEmpty())throw new IOException("Recompiler produced no REL coverage");
  List<long[]> relChunks=chunks(rel);
  byte[] image=Files.readAllBytes(new File(relGenerated,"rel_image.bin").toPath());
  long moduleId=be32(image,0),sectionCount=be32(image,0x0C),infoOffset=be32(image,0x10),version=be32(image,0x1C);
  List<long[]> sections=new ArrayList<>();// {index,fileOffset,size}
  for(long i=0;i<sectionCount;i++){
   long raw=be32(image,infoOffset+i*8),size=be32(image,infoOffset+i*8+4);
   if((raw&1)!=0&&size!=0)sections.add(new long[]{i,raw&~1L,size});
  }
  if(sections.isEmpty())throw new IOException("REL has no executable sections");
  long firstSize=sections.get(0)[2];List<Long> starts=new ArrayList<>();
  for(long[] r:rel.code)if(r[1]-r[0]==firstSize)starts.add(r[0]);
  if(starts.size()!=1)throw new IOException("Cannot find the REL executable section in its coverage ranges");
  long base=starts.get(0)-sections.get(0)[1];
  List<long[]> linked=new ArrayList<>();// {index,linkedStart,size}
  for(long[] s:sections)linked.add(new long[]{s[0],base+s[1],s[2]});
  for(long[] a:rel.code)for(long[] c:codeRanges)if(a[0]<c[1]&&c[0]<a[1])
   throw new IOException(String.format(Locale.ROOT,"REL range 0x%08X overlaps DOL range 0x%08X",a[0],c[0]));
  for(long[] r:relChunks){
   Long hash=null;
   for(long[] s:linked)if(s[1]<=r[0]&&r[1]<=s[1]+s[2]){long lo=r[0]-base;if(lo<0||lo+(r[1]-r[0])>image.length)throw new IOException("REL range outside image");hash=fnv(image,lo,r[1]-r[0]);break;}
   if(hash==null)throw new IOException(String.format(Locale.ROOT,"range [0x%08X,0x%08X) not inside one REL section",r[0],r[1]));
   entries.add(new long[]{r[0],r[1],hash});
  }
  codeRanges.addAll(rel.code);codeRanges.sort(BY_RANGE);
  smcRanges.addAll(smc(new File(relGenerated,"generated_smc.txt")));smcRanges.sort(BY_RANGE);
  entries.sort((a,b)->a[0]!=b[0]?Long.compare(a[0],b[0]):a[1]!=b[1]?Long.compare(a[1],b[1]):Long.compareUnsigned(a[2],b[2]));

  StringBuilder out=new StringBuilder("// Generated by gen_module_tables.py — do not edit.\n");
  out.append("static const StaticRecompRange s_code_ranges[] = {\n");
  for(long[] r:codeRanges)out.append(String.format(Locale.ROOT,"    {0x%08Xu, 0x%08Xu},\n",r[0],r[1]));
  out.append("};\n").append("#define MODULE_CODE_RANGE_COUNT ").append(codeRanges.size()).append("u\n");
  out.append("static const StaticRecompRange s_smc_ranges[] = {\n");
  if(smcRanges.isEmpty())out.append("    {0u, 0u}, /* C and MSVC do not support zero-sized arrays. */\n");
  for(long[] r:smcRanges)out.append(String.format(Locale.ROOT,"    {0x%08Xu, 0x%08Xu},\n",r[0],r[1]));
  out.append("};\n").append("#define MODULE_SMC_RANGE_COUNT ").append(smcRanges.size()).append("u\n");
  out.append("static const StaticRecompRange s_chunk_ranges[] = {\n");
  for(long[] e:entries)out.append(String.format(Locale.ROOT,"    {0x%08Xu, 0x%08Xu},\n",e[0],e[1]));
  out.append("};\n").append("#define MODULE_CHUNK_RANGE_COUNT ").append(entries.size()).append("u\n");
  out.append("static const u64 s_chunk_hashes[] = {\n");
  for(long[] e:entries)out.append(String.format(Locale.ROOT,"    0x%016Xu,\n",e[2]));
  out.append("};\n");
  out.append("static const StaticRecompRelSection s_rel_sections[] = {\n");
  for(long[] s:linked)out.append(String.format(Locale.ROOT,"    {%du, %du, 0x%08Xu, 0x%08Xu},\n",moduleId,s[0],s[1],s[2]));
  out.append("};\n");
  out.append("static const StaticRecompRelModule s_rel_modules[] = {\n");
  out.append(String.format(Locale.ROOT,"    {%du, %du, %du, 0x%Xu, 0x%Xu, s_rel_sections, %du},\n",moduleId,version,sectionCount,infoOffset,(long)image.length,linked.size()));
  out.append("};\n").append("#define MODULE_REL_MODULE_COUNT 1u\n");
  Files.write(output.toPath(),out.toString().getBytes("UTF-8"));
 }

 /** Host check: java ModuleTables <dol generated> <main.dol> <rel generated> <out>. */
 public static void main(String[] args)throws Exception{write(new File(args[0]),new File(args[1]),new File(args[2]),new File(args[3]));}
}
