package io.github.bittahbandit1.turbulence;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Locale;

/** Shows Turbulence's folder (Android/data/.../files) as "Turbulence" in the system Files app. */
public final class FilesProvider extends DocumentsProvider {
 static final String AUTHORITY="io.github.bittahbandit1.turbulence.files";
 static final String ROOT="turbulence";
 private static final String[] ROOT_COLUMNS={Root.COLUMN_ROOT_ID,Root.COLUMN_FLAGS,Root.COLUMN_ICON,Root.COLUMN_TITLE,Root.COLUMN_SUMMARY,Root.COLUMN_DOCUMENT_ID,Root.COLUMN_AVAILABLE_BYTES};
 private static final String[] DOCUMENT_COLUMNS={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_FLAGS,Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED};

 static File base(android.content.Context context){File external=context.getExternalFilesDir(null);return external!=null?external:context.getFilesDir();}
 private File base(){return base(getContext());}
 private File file(String id)throws FileNotFoundException{
  if(id==null||!id.startsWith("/"))throw new FileNotFoundException(String.valueOf(id));
  File f=new File(base(),id.substring(1));
  try{String root=base().getCanonicalPath(),path=f.getCanonicalPath();if(!path.equals(root)&&!path.startsWith(root+File.separator))throw new FileNotFoundException(id);}catch(IOException e){throw new FileNotFoundException(id);}
  return f;
 }
 private String id(File f){String root=base().getAbsolutePath(),path=f.getAbsolutePath();return path.equals(root)?"/":path.substring(root.length());}
 private static String name(String name)throws FileNotFoundException{if(name==null||name.isEmpty()||name.contains("/")||name.equals(".")||name.equals(".."))throw new FileNotFoundException("Invalid name");return name;}

 @Override public boolean onCreate(){return true;}
 @Override public Cursor queryRoots(String[] projection){
  MatrixCursor c=new MatrixCursor(projection!=null?projection:ROOT_COLUMNS);base().mkdirs();
  c.newRow().add(Root.COLUMN_ROOT_ID,ROOT).add(Root.COLUMN_FLAGS,Root.FLAG_SUPPORTS_CREATE|Root.FLAG_SUPPORTS_IS_CHILD|Root.FLAG_LOCAL_ONLY)
   .add(Root.COLUMN_ICON,getContext().getApplicationInfo().icon).add(Root.COLUMN_TITLE,"Turbulence")
   .add(Root.COLUMN_SUMMARY,"Game files, saves, settings and logs").add(Root.COLUMN_DOCUMENT_ID,"/").add(Root.COLUMN_AVAILABLE_BYTES,base().getUsableSpace());
  return c;
 }
 @Override public Cursor queryDocument(String id,String[] projection)throws FileNotFoundException{MatrixCursor c=new MatrixCursor(projection!=null?projection:DOCUMENT_COLUMNS);add(c,file(id));return c;}
 @Override public Cursor queryChildDocuments(String parent,String[] projection,String sort)throws FileNotFoundException{
  MatrixCursor c=new MatrixCursor(projection!=null?projection:DOCUMENT_COLUMNS);File[] children=file(parent).listFiles();
  if(children!=null)for(File child:children)add(c,child);
  return c;
 }
 @Override public ParcelFileDescriptor openDocument(String id,String mode,CancellationSignal signal)throws FileNotFoundException{return ParcelFileDescriptor.open(file(id),ParcelFileDescriptor.parseMode(mode));}
 @Override public String createDocument(String parent,String mime,String displayName)throws FileNotFoundException{
  File dir=file(parent);String clean=name(displayName);File f=new File(dir,clean);
  int dot=clean.lastIndexOf('.');String stem=dot>0&&!Document.MIME_TYPE_DIR.equals(mime)?clean.substring(0,dot):clean,ext=stem.equals(clean)?"":clean.substring(dot);
  for(int n=1;f.exists();n++)f=new File(dir,stem+" ("+n+")"+ext);
  try{if(Document.MIME_TYPE_DIR.equals(mime)?!f.mkdir():!f.createNewFile())throw new FileNotFoundException("Cannot create "+f.getName());}catch(IOException e){throw new FileNotFoundException(e.getMessage());}
  return id(f);
 }
 @Override public void deleteDocument(String id)throws FileNotFoundException{File f=file(id);if(f.equals(base())||!delete(f))throw new FileNotFoundException("Cannot delete "+id);}
 @Override public String renameDocument(String id,String displayName)throws FileNotFoundException{
  File f=file(id);File to=new File(f.getParentFile(),name(displayName));
  if(f.equals(base())||to.exists()||!f.renameTo(to))throw new FileNotFoundException("Cannot rename "+id);
  return id(to);
 }
 @Override public boolean isChildDocument(String parent,String id){return parent.equals("/")?id.startsWith("/"):id.startsWith(parent+"/");}
 @Override public String getDocumentType(String id)throws FileNotFoundException{return mime(file(id));}

 private static boolean delete(File f){File[] children=f.listFiles();if(children!=null)for(File child:children)delete(child);return f.delete();}
 private static String mime(File f){
  if(f.isDirectory())return Document.MIME_TYPE_DIR;
  String n=f.getName();int dot=n.lastIndexOf('.');
  if(dot>=0){String ext=n.substring(dot+1).toLowerCase(Locale.ROOT);if(ext.equals("ini")||ext.equals("log")||ext.equals("txt"))return "text/plain";String m=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);if(m!=null)return m;}
  return "application/octet-stream";
 }
 private void add(MatrixCursor c,File f){
  boolean root=f.equals(base());int flags=0;
  if(f.isDirectory())flags|=Document.FLAG_DIR_SUPPORTS_CREATE;else flags|=Document.FLAG_SUPPORTS_WRITE;
  if(!root)flags|=Document.FLAG_SUPPORTS_DELETE|Document.FLAG_SUPPORTS_RENAME;
  c.newRow().add(Document.COLUMN_DOCUMENT_ID,id(f)).add(Document.COLUMN_DISPLAY_NAME,root?"Turbulence":f.getName()).add(Document.COLUMN_MIME_TYPE,mime(f))
   .add(Document.COLUMN_FLAGS,flags).add(Document.COLUMN_SIZE,f.isDirectory()?null:f.length()).add(Document.COLUMN_LAST_MODIFIED,f.lastModified());
 }
}
