package com.safesteps.app;

import android.graphics.Bitmap;
import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;

final class InvitationQr {
    static Bitmap image(String code) throws WriterException {
        BitMatrix qr=new QRCodeWriter().encode(FamilyCode.parse(code),BarcodeFormat.QR_CODE,288,288);
        int[] pixels=new int[288*288];
        for(int y=0;y<288;y++)for(int x=0;x<288;x++)pixels[y*288+x]=qr.get(x,y)?0xff142f27:0xffffffff;
        return Bitmap.createBitmap(pixels,288,288,Bitmap.Config.ARGB_8888);
    }
    static String read(LuminanceSource source) throws ReaderException {
        String value=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText();
        return FamilyCode.display(FamilyCode.parse(value));
    }
}
