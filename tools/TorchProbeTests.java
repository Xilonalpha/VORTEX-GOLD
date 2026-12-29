package com.chemscanner.omniscient.optical;
public class TorchProbeTests{
    private static int checks;
    private static void ok(boolean b){checks++;if(!b)throw new AssertionError("check "+checks);}
    public static void main(String[] args){
        for(int n=0;n<16;n++){
            int[] w=TorchProbe.widths(n);
            for(int error:new int[]{-60,0,60}){
                TorchProbe.Receiver rx=new TorchProbe.Receiver();Integer value=null;
                for(int width:w)value=rx.pulse(width+error,TorchProbe.GAP_MS-error);
                ok(value!=null&&value==n);
            }
            for(int bit=1;bit<9;bit++){
                TorchProbe.Receiver rx=new TorchProbe.Receiver();Integer value=null;
                for(int i=0;i<9;i++)value=rx.pulse(i==bit?(w[i]==TorchProbe.ZERO_MS?TorchProbe.ONE_MS:TorchProbe.ZERO_MS):w[i],750);
                ok(value==null);
            }
            TorchProbe.Receiver rx=new TorchProbe.Receiver();Integer value=null;
            for(int i=0;i<9;i++)value=rx.pulse(w[i],i==3?200:750);
            ok(value==null);
        }
        ok(TorchProbe.MAX_DURATION_MS<=12000);
        System.out.println("Torch pulse probe: "+checks+" checks PASS; bounded "+TorchProbe.MAX_DURATION_MS+" ms");
    }
}
