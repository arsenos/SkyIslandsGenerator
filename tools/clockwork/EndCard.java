import java.awt.*;import java.awt.geom.*;import java.awt.image.*;import java.io.*;import java.util.*;import javax.imageio.*;
/** The last screen of the trailer: black, our logo, the name, the slogan. Pixel art, drawn small and made four times bigger. */
public class EndCard{
  // Pull #40: the logo and the name of the trailer's last screen as two pictures for film/FilmPage. The logo is a stand-in until Sam picks one.
  static final int CLEAR=-1;
  static final int W=480,H=270;static final int[] GOLD={0xF6E3A8,0xE8BE62,0xD9A441,0xB8862F,0x7A5520,0x3C2810},COP={0xF0A878,0xC4703A,0x9A4B1E,0x6E3A1E},PUR={0xD9C8FF,0xA98BFF,0x7A4FE0,0x5A2FC8,0x2C1675},TEAL={0xC8FBFF,0x5FD6D8,0x4FD1D9,0x0A626D,0x06363E};
  static int[] p=new int[W*H];
  static void set(double x,double y,int c){int a=(int)Math.floor(x),b=(int)Math.floor(y);if(a>=0&&b>=0&&a<W&&b<H)p[b*W+a]=c;}
  static int get(int x,int y){return x>=0&&y>=0&&x<W&&y<H?p[y*W+x]:0;}
  static int mix(int a,int b,double t){t=Math.max(0,Math.min(1,t));int r=0;for(int s=0;s<24;s+=8)r|=(int)Math.round(((a>>s)&255)*(1-t)+((b>>s)&255)*t)<<s;return r;}
  static void glow(double cx,double cy,double r,int c,double g){}
  static void gear(double cx,double cy,double in,double out,int teeth,double turn,int[] m){double th=out*.13;for(int y=(int)(cy-out-14);y<=cy+out+14;y++)for(int x=(int)(cx-out-14);x<=cx+out+14;x++){double dx=x+.5-cx,dy=y+.5-cy,d=Math.hypot(dx,dy),a=Math.atan2(dy,dx)+turn;double u=((a/(2*Math.PI)*teeth)%1+1)%1;boolean tooth=Math.abs(u-.5)<.27-(d-out)*.008;double edge=tooth?out+th:out;if(d<in||d>edge)continue;
    double l=(-dx-dy)/d*.707;int c=l>.45?m[1]:l>-.35?m[2]:m[3];if(d>edge-1.4||d>out-1.4&&!tooth)c=l>-.1?m[0]:m[4];if(d<in+1.5)c=l>.0?m[4]:m[0];double mid=(in+out)/2;if(Math.abs(d-mid)<.8)c=m[4];else if(Math.abs(d-mid-1.4)<.7)c=l>0?m[1]:m[3];set(x,y,c);}}
  static void rivet(double x,double y,int[] m){for(int j=-2;j<=2;j++)for(int i=-2;i<=2;i++)if(i*i+j*j<=5)set(x+i,y+j,i+j<-1?m[0]:i+j>1?m[4]:m[1]);}
  static void crystal(double cx,double cy,int w,int h,int[] m){glow(cx,cy,h*1.3,m[2],.55);for(int y=-h;y<=h;y++){double half=y<-h*.35?(y+h)/(h*.65)*w:y>h*.3?(h-y)/(h*.7)*w:w;for(int x=-(int)half;x<=half;x++){double u=x/(double)w;int c=u<-.35?m[1]:u<.1?m[0]:u<.5?m[2]:m[3];if(y>h*.3)c=u<-.3?m[2]:u<.15?m[1]:m[3];if(Math.abs(x)>=half-.9)c=m[4];set(cx+x,cy+y,c);}}}
  static void island(double cx,double cy,Random r){int w=33;double[] n=new double[w*2+1];for(int i=0;i<n.length;i++)n[i]=r.nextDouble();
    for(int x=-w;x<=w;x++){double u=Math.abs(x)/(double)w;int top=(int)(cy-3*Math.cos(u*1.57)+(Math.abs(x)%9<4?0:.6));double dep=27*Math.pow(1-u,.8)*(.72+.45*n[(x+w)/3*3%n.length])+3;for(int y=0;y<dep;y++){int c;if(y==0)c=0x8FE6A0;else if(y<3)c=0x2E9A55;else if(y<4+n[x+w]*2)c=0x1B6B33;else{double q=((x*7+y*13)&15)/15.;c=mix(x<-5?0x8A7BC8:x<9?0x5D52A0:0x3A3278,0x1F1A4C,y/dep*.75+(q>.8?.18:0));}set(cx+x,top+y,c);}}
    for(int y=0;y<34;y++)for(int x=0;x<4;x++)if(y<28||r.nextDouble()<.5)set(cx+19+x,cy-1+y,mix(x==1?0xC8FBFF:x==3?0x0A8A96:0x4FD1D9,0x12133C,Math.max(0,(y-16)/20.)));
    house(cx-13,cy-3,11,9,8);house(cx+1,cy-3,9,19,10);for(int[] t:new int[][]{{-25,7},{12,6},{-20,5}}){for(int y=0;y<3;y++)set(cx+t[0],cy-2-y,0x6E3A1E);for(int y=0;y<t[1];y++)for(int x=-(y+1)/2;x<=(y+1)/2;x++)set(cx+t[0]+x,cy-4-t[1]+y,x<0?0x8FE6A0:0x1B6B33);}
    crystal(cx-2,cy+31,3,8,PUR);}
  static void house(double x,double y,int w,int h,int roof){for(int j=0;j<h;j++)for(int i=0;i<w;i++)set(x+i,y-j,i==0||i==w-1||j%5==4?0x4A3F86:i<w/2?0xB9AEE8:0x8478C4);for(int j=0;j<roof;j++){double hw=(w/2.+1.5)*(1-j/(double)roof);for(double i=-hw;i<=hw;i++)set(x+w/2.+i,y-h-j,i<0?PUR[1]:PUR[3]);}
    set(x+w/2,y-h-roof,GOLD[0]);for(int j=3;j<h-2;j+=6)for(int k=0;k<2;k++)for(int i=0;i<2;i++)set(x+w/2-1+i,y-j-k,0xFFE39A);glow(x+w/2.,y-h/2.,9,0xFFD070,.35);}
  static Font font(float s){for(String n:new String[]{"Cinzel","Trajan Pro","Constantia","Georgia"}){Font f=new Font(n,Font.BOLD,10);if(f.getFamily().equalsIgnoreCase(n))return f.deriveFont(s);}return new Font("Serif",Font.BOLD,10).deriveFont(s);}
  static void text(String t,double cy,float size,double track,int top,int bot,boolean big){Font f=font(size);BufferedImage b=new BufferedImage(W,H,BufferedImage.TYPE_INT_ARGB);Graphics2D g=b.createGraphics();g.setFont(f);g.setColor(Color.WHITE);FontMetrics m=g.getFontMetrics();double w=-track;for(char c:t.toCharArray())w+=m.charWidth(c)+track;double x=(W-w)/2;for(char c:t.toCharArray()){g.drawString(""+c,(int)Math.round(x),(int)cy);x+=m.charWidth(c)+track;}g.dispose();if(w>W-20)System.out.println("TOO WIDE "+t+" "+w);
    boolean[] on=new boolean[W*H];int y0=H,y1=0;for(int i=0;i<on.length;i++)if((b.getRGB(i%W,i/W)>>>24)>127){on[i]=true;y0=Math.min(y0,i/W);y1=Math.max(y1,i/W);}
    if(big)for(int i=0;i<on.length;i++)if(on[i]){int xx=i%W,yy=i/W;for(int j=-1;j<=3;j++)for(int k=-1;k<=1;k++)if(!on[Math.min(on.length-1,(yy+j)*W+xx+k)])set(xx+k,yy+j,j>1?0x1A1006:0x3C2810);}
    for(int i=0;i<on.length;i++)if(on[i]){int xx=i%W,yy=i/W;int c=mix(top,bot,(yy-y0)/(double)Math.max(1,y1-y0));if(big&&!on[i-W])c=0xFFF3D0;set(xx,yy,c);}}
  static void draw(String s1,String s2,double turn){Arrays.fill(p,CLEAR);
    double cx=240,cy=91;
    gear(cx-73,cy+45,9,17,10,-turn*3+.2,COP2());crystal(cx-73,cy+45,3,5,TEAL);gear(cx+73,cy+45,9,17,10,-turn*3,COP2());crystal(cx+73,cy+45,3,5,TEAL);
    for(int y=(int)cy-54;y<=cy+54;y++)for(int x=(int)cx-54;x<=cx+54;x++){double d=Math.hypot(x+.5-cx,y+.5-cy);if(d<54){double v=(y-cy+54)/108;set(x,y,mix(mix(0x0B0C30,0x33258A,v),0x5A2FC8,Math.max(0,v-.6)));}}
    Random q=new Random(3);for(int i=0;i<40;i++){double a=q.nextDouble()*6.28,d=Math.sqrt(q.nextDouble())*50;if(Math.sin(a)*d<14)set(cx+Math.cos(a)*d,cy+Math.sin(a)*d,i%3==0?0xFFF3D0:0x8E8ACB);}
    for(int k=0;k<3;k++)for(int x=-52;x<=52;x++){double yy=cy+36+k*5+2.5*Math.sin(x*.16+k*2.1);for(int y=(int)yy;y<cy+54;y++)if(Math.hypot(x,y-cy)<53)set(cx+x,y,new int[]{0x4A35A8,0x3A2A90,0x2A1F70}[k]);}
    island(cx,cy+2,new Random(5));gear(cx,cy,52,66,18,turn,GOLD);for(int i=0;i<12;i++){double a=i*Math.PI/6+Math.PI/12+turn;rivet(cx+Math.cos(a)*62.3,cy+Math.sin(a)*62.3,GOLD);}crystal(cx,cy-65,8,15,PUR);
    text("THE FLOATING ISLES",202,34,2.2,0xFFE39A,0xC98A2E,true);
    for(int x=-110;x<=110;x++){int c=Math.abs(x)<4?GOLD[0]:mix(GOLD[2],0x000004,Math.abs(x)/112.);set(cx+x,214,c);if(Math.abs(x)<70)set(cx+x,215,mix(GOLD[4],0x000004,Math.abs(x)/72.));}crystal(cx,214,3,5,PUR);
    }
  static int[] COP2(){return new int[]{0xF0A878,0xD8854E,0xC4703A,0x9A4B1E,0x6E3A1E};}
    static void cut(int x0,int y0,int w,int h,int k,File f)throws IOException{BufferedImage o=new BufferedImage(w*k,h*k,BufferedImage.TYPE_INT_ARGB);
    for(int y=0;y<h*k;y++)for(int x=0;x<w*k;x++){int c=p[(y0+y/k)*W+x0+x/k];o.setRGB(x,y,c==CLEAR?0:0xFF000000|c);}ImageIO.write(o,"png",f);}
  public static void main(String[] a)throws Exception{draw("","",0);File d=new File(a[0]);cut(147,10,186,157,4,new File(d,"TrailerLogo.png"));cut(44,175,392,45,3,new File(d,"TrailerName.png"));System.out.println("font "+font(10).getFamily());}
}
