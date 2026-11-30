package com.safesteps.app;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

final class FamilyCode {
    private static final String ALPHABET="23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final SecureRandom RANDOM=new SecureRandom();
    static String create(){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<24;i++)out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return out.toString();
    }
    static String parse(String input){
        String code=input.trim().toUpperCase(Locale.ROOT).replaceAll("[-\\s]","");
        if(!code.matches("[2-9A-HJ-NP-Z]{24}"))throw new IllegalArgumentException("Enter the six groups from your parent's invitation.");
        return code;
    }
    static String display(String code){return code.replaceAll("(.{4})(?!$)","$1-");}
    private static byte[] derive(String code,String purpose)throws GeneralSecurityException{
        return MessageDigest.getInstance("SHA-256").digest(("SafeSteps v1 "+purpose+" "+code).getBytes(StandardCharsets.UTF_8));
    }
    static String room(String code)throws GeneralSecurityException{
        StringBuilder hex=new StringBuilder();
        for(byte b:derive(code,"room"))hex.append(String.format(Locale.ROOT,"%02x",b&255));
        return hex.toString();
    }
    static String seal(String code,String field,String body)throws GeneralSecurityException{
        byte[] iv=new byte[12];RANDOM.nextBytes(iv);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(derive(code,field),"AES"),new GCMParameterSpec(128,iv));
        byte[] encrypted=c.doFinal(body.getBytes(StandardCharsets.UTF_8)),bytes=Arrays.copyOf(iv,12+encrypted.length);
        System.arraycopy(encrypted,0,bytes,12,encrypted.length);
        return Base64.getEncoder().encodeToString(bytes);
    }
    static String open(String code,String field,String body)throws GeneralSecurityException{
        byte[] bytes=Base64.getDecoder().decode(body);
        if(bytes.length<28)throw new GeneralSecurityException("Incomplete encrypted update.");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(derive(code,field),"AES"),new GCMParameterSpec(128,bytes,0,12));
        return new String(c.doFinal(bytes,12,bytes.length-12),StandardCharsets.UTF_8);
    }
}
