package com.safesteps.app;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class BoundaryTest {
    private Boundary.Point p(double x,double y){return new Boundary.Point(y/Boundary.METERS_PER_DEGREE,x/Boundary.METERS_PER_DEGREE);}
    private List<Boundary.Point> square(){return Arrays.asList(p(0,0),p(100,0),p(100,100),p(0,100));}

    @Test public void measuresNearestEdgeInMeters(){
        assertEquals(Boundary.Zone.INSIDE,Boundary.classify(p(50,50),4,square()));
        assertEquals(Boundary.Zone.NEAR,Boundary.classify(p(50,10),4,square()));
        assertEquals(Boundary.Zone.NEAR,Boundary.classify(p(-2,50),4,square()));
        assertEquals(Boundary.Zone.OUTSIDE,Boundary.classify(p(-40,50),4,square()));
    }
    @Test public void missingFenceAndInaccurateGpsAreUnknown(){
        assertEquals(Boundary.Zone.WAITING,Boundary.classify(p(1,1),3,Collections.emptyList()));
        for(double accuracy:new double[]{0,36,Double.NaN}) assertEquals(Boundary.Zone.WAITING,Boundary.classify(p(50,50),accuracy,square()));
    }
    @Test public void mapAndBoundaryShareTheGpsAccuracyLimit(){
        assertTrue(Boundary.reliableAccuracy(35));
        for(double accuracy:new double[]{0,-1,35.01,500,Double.NaN,Double.POSITIVE_INFINITY})
            assertFalse(Boundary.reliableAccuracy(accuracy));
    }
    @Test public void needsConsecutiveFixesAndDoesNotReportStaleInside(){
        Boundary.Tracker t=new Boundary.Tracker();
        assertEquals(Boundary.Zone.WAITING,t.accept(Boundary.Zone.INSIDE));
        assertEquals(Boundary.Zone.INSIDE,t.accept(Boundary.Zone.INSIDE));
        assertEquals(Boundary.Zone.WAITING,t.accept(Boundary.Zone.OUTSIDE));
        assertEquals(Boundary.Zone.WAITING,t.accept(Boundary.Zone.OUTSIDE));
        assertEquals(Boundary.Zone.OUTSIDE,t.accept(Boundary.Zone.OUTSIDE));
        assertEquals(Boundary.Zone.WAITING,t.accept(Boundary.Zone.WAITING));
        assertEquals(Boundary.Zone.WAITING,t.accept(Boundary.Zone.NEAR));
        assertEquals(Boundary.Zone.NEAR,t.accept(Boundary.Zone.NEAR));
    }
    @Test public void rejectsCrossingsDuplicatesAndTinyAreas(){
        assertTrue(Boundary.valid(square()));
        assertFalse(Boundary.valid(Arrays.asList(p(0,0),p(100,100),p(0,100),p(100,0))));
        assertFalse(Boundary.valid(Arrays.asList(p(0,0),p(0,0),p(100,0),p(0,100))));
        assertFalse(Boundary.valid(Arrays.asList(p(0,0),p(2,0),p(0,2))));
    }
    @Test public void supportsNeighborhoodsAcrossDateLine(){
        List<Boundary.Point> area=Arrays.asList(new Boundary.Point(0,179.999),new Boundary.Point(0,-179.999),
                new Boundary.Point(.002,-179.999),new Boundary.Point(.002,179.999));
        assertTrue(Boundary.valid(area));assertEquals(Boundary.Zone.INSIDE,Boundary.classify(new Boundary.Point(.001,180),3,area));
    }
    @Test public void snapsNearbyCornersToSidewalkSegmentsOnly(){
        List<Boundary.Point> draft=square();
        Sidewalks.Match m=Sidewalks.match(draft,Collections.singletonList(Arrays.asList(p(-25,5),p(125,5))));
        assertEquals(2,m.matched);assertEquals(p(0,5).lat,m.points.get(0).lat,1e-8);
        assertSame(draft.get(2),m.points.get(2));assertTrue(Boundary.valid(m.points));
        assertEquals(0,Sidewalks.match(draft,Collections.emptyList()).matched);
    }
}
