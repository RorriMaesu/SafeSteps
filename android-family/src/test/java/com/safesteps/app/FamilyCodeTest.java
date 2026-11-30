package com.safesteps.app;

import org.junit.Test;
import java.security.GeneralSecurityException;
import java.util.Locale;
import static org.junit.Assert.*;

public class FamilyCodeTest {
    @Test public void typedAndSharedCodesIdentifyTheSameFamily() throws Exception {
        String code=FamilyCode.create();
        assertEquals(code,FamilyCode.parse(FamilyCode.display(code).toLowerCase(Locale.ROOT)));
        assertEquals(64,FamilyCode.room(code).length());
        assertNotEquals(FamilyCode.room(code),FamilyCode.room(FamilyCode.create()));
    }
    @Test public void encryptedPayloadsHaveFreshNoncesAndSeparateKeys() throws Exception {
        String code=FamilyCode.create(),a=FamilyCode.seal(code,"report","walking");
        assertEquals("walking",FamilyCode.open(code,"report",a));
        assertNotEquals(a,FamilyCode.seal(code,"report","walking"));
        try{FamilyCode.open(code,"settings",a);fail("another field accepted the packet");}catch(GeneralSecurityException expected){}
        try{FamilyCode.open(FamilyCode.create(),"report",a);fail("another family accepted the packet");}catch(GeneralSecurityException expected){}
    }
    @Test(expected=IllegalArgumentException.class) public void incompleteInvitationIsRejected(){FamilyCode.parse("ABCD-2345");}
}
