package top.niunaijun.blackbox.core.system;

import java.io.*;
import java.util.Properties;

/** Metadata is useful for cleanup only when it also matches the current live PID fingerprint. */
public final class ProcessSlotOwner {
    public final int slot, region;
    public final String pkg, process;
    public final ProcessFingerprint fingerprint;
    public ProcessSlotOwner(int slot,int region,String pkg,String process,ProcessFingerprint fingerprint) {
        this.slot=slot;this.region=region;this.pkg=pkg;this.process=process;this.fingerprint=fingerprint;
    }
    public boolean belongsTo(int slot,int region,String pkg,String process) {
        return this.slot==slot && this.region==region && this.pkg.equals(pkg) && this.process.equals(process);
    }
    public byte[] encode() throws IOException {
        Properties p=new Properties();p.setProperty("slot",""+slot);p.setProperty("region",""+region);
        p.setProperty("package",pkg);p.setProperty("process",process);p.setProperty("pid",""+fingerprint.pid);
        p.setProperty("uid",""+fingerprint.uid);p.setProperty("started",""+fingerprint.started);
        ByteArrayOutputStream out=new ByteArrayOutputStream();p.store(out,"Ant process slot owner");return out.toByteArray();
    }
    public static ProcessSlotOwner read(File file) {
        try {
            if (!file.isFile() || file.length()>8192) return null;
            Properties p=new Properties();try(InputStream in=new FileInputStream(file)){p.load(in);}
            int slot=Integer.parseInt(p.getProperty("slot")),region=Integer.parseInt(p.getProperty("region"));
            int pid=Integer.parseInt(p.getProperty("pid")),uid=Integer.parseInt(p.getProperty("uid"));
            long start=Long.parseLong(p.getProperty("started"));String pkg=p.getProperty("package"),process=p.getProperty("process");
            if(slot<0||slot>=50||region<0||pid<=0||uid<0||start<=0||pkg==null||pkg.isEmpty()||process==null||process.isEmpty()) return null;
            return new ProcessSlotOwner(slot,region,pkg,process,new ProcessFingerprint(pid,uid,start));
        } catch(Exception malformed) { return null; }
    }
}
