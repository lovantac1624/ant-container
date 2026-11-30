package vn.antcontainer;
import java.util.Arrays;
public final class WindowPlacementGeometryTest {
    static void check(int[] actual, int... expected) {
        if (!Arrays.equals(actual, expected)) throw new AssertionError(Arrays.toString(actual));
    }
    public static void main(String[] args) {
        check(WindowPlacementGeometry.fit(120, 240, 660, 840, 1080, 2400), 120,240,660,840);
        check(WindowPlacementGeometry.fit(581, 1532, 660, 844, 1080, 2400),420,1532,660,844);
        check(WindowPlacementGeometry.fit(-20,-50,660,844,1080,2400),0,0,660,844);
        check(WindowPlacementGeometry.fit(900,2000,660,844,600,1000),0,156,600,844);
        check(WindowPlacementGeometry.fit(Integer.MAX_VALUE,Integer.MIN_VALUE,100,100,600,1000),500,0,100,100);
        if (WindowPlacementGeometry.fit(1,1,0,20,600,1000)!=null) throw new AssertionError();
        RegionLaunchQueue queue = new RegionLaunchQueue();
        queue.offer(8,-1,false); queue.offer(8,-1,true);
        RegionLaunchQueue.Request request = queue.poll();
        if (request.target!=8 || !request.windowed || queue.poll()!=null) throw new AssertionError();
        queue.offer(9,-1); if (queue.poll().windowed) throw new AssertionError();
        System.out.println("Window placement geometry and launch-mode queue: PASS");
    }
}
