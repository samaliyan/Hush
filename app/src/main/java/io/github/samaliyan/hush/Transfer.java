package io.github.samaliyan.hush;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.security.SecureRandom;

final class Transfer {
    private static final String[] TEXT={"plans","allow_numbers","block_numbers","allow_words","block_words","review_words"};
    private static final String[] FLAGS={"smart","ad_lines","learning","split_learning","review_alert"};
    static void run(Context context,Uri uri,String password,boolean export)throws Exception{
        execute(context,uri,password,export,false);
    }
    static String execute(Context context,Uri uri,String password,boolean export,boolean preview)throws Exception{
        Prefs p=new Prefs(context);
        byte[] salt=new byte[16],iv=new byte[12],input;
        if(export){
            SecureRandom random=new SecureRandom();random.nextBytes(salt);random.nextBytes(iv);
            Properties props=new Properties();props.setProperty("format","23");
            for(String key:TEXT)props.setProperty(key,key.equals("plans")?String.join("\n",p.plans()):p.p.getString(key,""));
            for(String key:FLAGS)props.setProperty(key,String.valueOf(p.p.getBoolean(key,!key.equals("review_alert")&&!key.equals("split_learning"))));
            props.setProperty("thresholds",p.reviewAt()+","+p.removeAt());
            props.setProperty("sensitivity",String.valueOf(p.sensitivity()));
            props.setProperty("delay",String.valueOf(p.delay()));
            props.setProperty("retention",String.valueOf(p.retention()));
            ByteArrayOutputStream data=new ByteArrayOutputStream();props.store(data,null);input=data.toByteArray();
            if(input.length>1000000)throw new IOException();
        }else try(DataInputStream data=new DataInputStream(context.getContentResolver().openInputStream(uri))){
            if(data.readInt()!=0x48553232)throw new IOException();
            data.readFully(salt);data.readFully(iv);int size=data.readInt();
            if(size<16||size>1000016)throw new IOException();
            input=new byte[size];data.readFully(input);
        }
        PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,600000,256);
        byte[] key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        spec.clearPassword();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(export?Cipher.ENCRYPT_MODE:Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
        Arrays.fill(key,(byte)0);
        byte[] result=cipher.doFinal(input);
        if(export){
            try(DataOutputStream out=new DataOutputStream(context.getContentResolver().openOutputStream(uri,"wt"))){
                out.writeInt(0x48553232);out.write(salt);out.write(iv);out.writeInt(result.length);out.write(result);
            }
        }else{
            Properties props=new Properties();props.load(new ByteArrayInputStream(result));
            String version=props.getProperty("format","22");
            if(!version.equals("22")&&!version.equals("23"))throw new IOException();
            long sensitivity=Long.parseLong(props.getProperty("sensitivity"));
            long delay=Long.parseLong(props.getProperty("delay"));
            long days=Long.parseLong(props.getProperty("retention"));
            if(sensitivity<0||sensitivity>2||delay< -1||delay>86400000L||!Arrays.asList(7L,14L,30L,60L,90L).contains(days))throw new IOException();
            String plans=props.getProperty("plans","");
            for(String rule:plans.split("\n")){
                if(rule.isEmpty())continue;
                String[] parts=rule.split("[|]",-1);
                if(parts.length!=12||rule.substring(rule.indexOf('|')+1).replace("|","").trim().isEmpty())throw new IOException();
                Rules.Action.valueOf(parts[0]);
            }
            String[] limits=props.getProperty("thresholds").split(",");
            int lo=Integer.parseInt(limits[0]),hi=Integer.parseInt(limits[1]);
            if(lo<1||lo>=hi||hi>100)throw new IOException();
            if(preview){
                StringBuilder info=new StringBuilder("Hush "+version+" · "+p.reviewAt()+"/"+p.removeAt()+" → "+lo+"/"+hi);
                for(String name:TEXT){
                    String text=props.getProperty(name,"");
                    info.append("\n").append(name).append("  ").append(text.isEmpty()?0:text.split("\n").length);
                }
                return info+"\nDelay (ms) "+delay+" · "+days+" days";
            }
            var e=p.p.edit();
            for(String name:TEXT)e.putString(name,props.getProperty(name,""));
            for(String name:FLAGS)e.putBoolean(name,Boolean.parseBoolean(props.getProperty(name)));
            e.putLong("review_at",lo).putLong("remove_at",hi).putLong("retention_days",Long.parseLong(props.getProperty("retention")))
                .putLong("sensitivity",Long.parseLong(props.getProperty("sensitivity"))).putLong("delay",Long.parseLong(props.getProperty("delay")));
            Cleaner.LOCK.lock();
            try{Cleaner.startFromNow(context);if(!e.commit())throw new IOException();}
            finally{Cleaner.LOCK.unlock();}
        }
        return "";
    }
}
