package ahnu.timetable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/** The picker can outlive the activity. Its state stores only a token, not course data. */
final class PendingIcs {
    private static final long RETENTION_MS=24L*60*60*1000;
    private final File directory;
    PendingIcs(File directory){this.directory=directory;}
    String stage(String body)throws IOException{
        Files.createDirectories(directory.toPath());
        File[] old=directory.listFiles();
        if(old!=null)for(File file:old){
            String name=file.getName();
            if(name.endsWith(".ics")&&file.lastModified()<System.currentTimeMillis()-RETENTION_MS)
                discard(name.substring(0,name.length()-4));
        }
        String token=UUID.randomUUID().toString();
        File file=file(token);
        try{
            Files.write(file.toPath(),body.getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
            return token;
        }catch(IOException failure){
            discard(token);
            throw failure;
        }
    }
    byte[] read(String token)throws IOException{
        File file=file(token);
        if(file==null||!file.isFile())throw new IllegalStateException("没有找到待保存的课表，请重新导出");
        return Files.readAllBytes(file.toPath());
    }
    void discard(String token){
        File file=file(token);
        if(file!=null)try{Files.deleteIfExists(file.toPath());}catch(IOException ignored){}
    }
    private File file(String token){
        return token!=null&&token.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            ?new File(directory,token+".ics"):null;
    }
}
