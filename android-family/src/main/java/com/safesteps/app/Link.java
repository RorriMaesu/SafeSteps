package com.safesteps.app;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import org.json.JSONObject;
import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.*;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;

final class Link {
    static final int PORT=41873;
    private static final String ALIAS="safesteps-family-host-ec";
    static synchronized KeyStore hostKeys() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (!store.containsAlias(ALIAS)) {
            Calendar until=Calendar.getInstance(); until.add(Calendar.YEAR,15);
            KeyGenParameterSpec spec=new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(new java.security.spec.ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(new X500Principal("CN=SafeSteps family phone"))
                    .setCertificateSerialNumber(new BigInteger(120,new SecureRandom())).setCertificateNotAfter(until.getTime()).build();
            KeyPairGenerator gen=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");
            gen.initialize(spec); gen.generateKeyPair(); store.load(null);
        }
        return store;
    }
    static String pin(java.security.cert.Certificate cert) throws GeneralSecurityException {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
    }
    static SSLServerSocket listen() throws Exception {
        KeyStore store=hostKeys();
        PrivateKey key=(PrivateKey)store.getKey(ALIAS,null);
        X509Certificate cert=(X509Certificate)store.getCertificate(ALIAS);
        X509KeyManager manager=new X509KeyManager() {
            public String chooseServerAlias(String t,Principal[] p,Socket s){return "EC".equalsIgnoreCase(t)?ALIAS:null;}
            public String[] getServerAliases(String t,Principal[] p){return "EC".equalsIgnoreCase(t)?new String[]{ALIAS}:null;}
            public X509Certificate[] getCertificateChain(String a){return new X509Certificate[]{cert};}
            public PrivateKey getPrivateKey(String a){return key;}
            public String chooseClientAlias(String[] t,Principal[] p,Socket s){return null;}
            public String[] getClientAliases(String t,Principal[] p){return null;}
        };
        SSLContext tls=SSLContext.getInstance("TLS"); tls.init(new KeyManager[]{manager},null,null);
        SSLServerSocket socket=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket();
        socket.setEnabledProtocols(new String[]{"TLSv1.2"}); socket.setReuseAddress(true);
        socket.setEnabledCipherSuites(new String[]{"TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256"});
        socket.bind(new InetSocketAddress(PORT),8); return socket;
    }
    static boolean validHost(String host) {
        if (!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        String[] octets=host.split("\\.");
        for(String n:octets) if(Integer.parseInt(n)>255) return false;
        return !octets[0].equals("0") && Integer.parseInt(octets[0])<224;
    }
    static String localHost() {
        String local="";
        try {
            for(NetworkInterface nic:Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for(InetAddress addr:Collections.list(nic.getInetAddresses())) {
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress()) continue;
                    String h=addr.getHostAddress();
                    byte[] ip=addr.getAddress();
                    if((ip[0]&255)==100 && (ip[1]&192)==64) return h;
                    if(addr.isSiteLocalAddress()) local=h;
                }
            }
        } catch(Exception ignored) { }
        return local;
    }
    static String invite(Family f,String host) throws Exception {
        if(!validHost(host)) throw new IOException("Enter this phone's Wi-Fi or Tailscale IPv4 address.");
        String secret=Family.token();
        synchronized(Family.LOCK) {
            if(!f.str("key").isEmpty()) throw new IOException("A child phone is already paired.");
            f.prefs.edit().putString("invite",secret).putLong("expires",System.currentTimeMillis()+600000).commit();
        }
        return "SS1 "+host+" "+pin(hostKeys().getCertificate(ALIAS))+" "+secret;
    }
    static String[] parse(String text) throws IOException {
        String[] parts=text.trim().split("\\s+");
        if(parts.length!=4 || !parts[0].equals("SS1") || !validHost(parts[1]) ||
                !parts[2].matches("[A-Za-z0-9_-]{43}") || !parts[3].matches("[A-Za-z0-9_-]{32}"))
            throw new IOException("Paste the complete invitation from the parent phone.");
        return parts;
    }
    static JSONObject call(String host,String expected,JSONObject request) throws Exception {
        X509TrustManager trust=new X509TrustManager() {
            public void checkServerTrusted(X509Certificate[] chain,String type) throws CertificateException {
                try { if(chain.length>0 && Family.same(expected,pin(chain[0]))) return; }
                catch(GeneralSecurityException e) {throw new CertificateException(e);}
                throw new CertificateException("Parent identity differs from invitation");
            }
            public void checkClientTrusted(X509Certificate[] c,String type) throws CertificateException {throw new CertificateException();}
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        };
        SSLContext tls=SSLContext.getInstance("TLS"); tls.init(null,new TrustManager[]{trust},null);
        try(SSLSocket socket=(SSLSocket)tls.getSocketFactory().createSocket()) {
            socket.setEnabledProtocols(new String[]{"TLSv1.2"}); socket.connect(new InetSocketAddress(host,PORT),4500);
            socket.setSoTimeout(5000); socket.startHandshake();
            write(socket,request); JSONObject result=read(socket);
            if(result.has("error")) throw new IOException(result.optString("error"));
            return result;
        }
    }
    static JSONObject read(Socket s) throws Exception {
        DataInputStream in=new DataInputStream(s.getInputStream());
        int n=in.readInt(); if(n<=0 || n>32768) throw new IOException("Invalid packet size");
        byte[] data=new byte[n]; in.readFully(data); return new JSONObject(new String(data,StandardCharsets.UTF_8));
    }
    static void write(Socket s,JSONObject data) throws IOException {
        byte[] bytes=data.toString().getBytes(StandardCharsets.UTF_8);
        DataOutputStream out=new DataOutputStream(s.getOutputStream()); out.writeInt(bytes.length); out.write(bytes); out.flush();
    }
}
