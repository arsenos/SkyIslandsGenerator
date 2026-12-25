// Pull #22: every line it prints must start with "ok". How to run: tools/pull-22-tests/README.md
package com.skyislands.cards;
import java.nio.file.*; import java.util.*; import java.awt.image.*; import javax.imageio.*; import java.io.*; import java.net.*; import com.sun.net.httpserver.*;
public class CardsTest { static void ok(String n,boolean b){ System.out.println((b?"ok   ":"FAIL ")+n); }
 static String[] l(String... x){return x;}
 static byte[] png(int w,int h,String k) throws Exception { BufferedImage i=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB); for(int x=0;x<w;x++)for(int y=0;y<h;y++)i.setRGB(x,y,x*7+y*991); ByteArrayOutputStream o=new ByteArrayOutputStream(); ImageIO.write(i,k,o); return o.toByteArray(); }
 public static void main(String[] a) throws Exception { Path d=Files.createTempDirectory("cs"); Path f=d.resolve("cards.json"); CardStore s=new CardStore(f,t->t.replace("badword","***")); s.load();
  ok("name needed",s.save(false,"p",null,l(" ","","",""),null,null).startsWith("Give your character"));
  ok("only name",s.save(false,"p",null,l("Mira Windborne","","",""),null,null)==null); ok("first in use",s.active(false,"p").title().equals("Mira Windborne"));
  for(int i=2;i<=5;i++) s.save(false,"p",null,l("Name "+i,"","",""),null,null); ok("6th refused",s.save(false,"p",null,l("x","","",""),null,null).startsWith("You can have 5")&&s.cards(false,"p").size()==5);
  for(int i=1;i<=3;i++) s.save(true,"i1",null,l("T"+i,"","",""),null,null); ok("4th island card refused",s.save(true,"i1",null,l("x","","",""),null,null).startsWith("An island can have 3"));
  ok("accents ok",s.problem(false,l("Éloïse d'Argent-Roux","","",""))==null); ok("signs refused",s.problem(false,l("<b>x","","",""))!=null); ok("filter",s.problem(true,l("T","a badword","")).contains("story")); ok("too long",s.problem(true,l("T".repeat(33),"","","")).startsWith("Too long: the title can have 32"));
  ok("line breaks go",CardStore.tidy("a\nb\u202e  c").equals("a b c"));
  s.use(false,"p",null); ok("none",s.active(false,"p")==null); String id=s.cards(false,"p").get(2).id; s.use(false,"p",id); ok("pick",s.active(false,"p").id.equals(id)); ok("unknown pick",!s.use(false,"p","zz"));
  ok("own picture not without one",s.save(true,"i1",s.cards(true,"i1").get(0).id,l("T","","",""),null,CardStore.Picture.OWN)==null&&s.cards(true,"i1").get(0).picture==CardStore.Picture.TOP);
  ok("first visit once",s.firstVisit("v","i1")&&!s.firstVisit("v","i1"));
  s.save(); CardStore b=new CardStore(f,t->t); b.load(); ok("saved and read back",b.cards(false,"p").size()==5&&b.active(false,"p").id.equals(id)&&!b.firstVisit("v","i1"));
  b.delete(false,"p",id); ok("delete used",b.active(false,"p")==null&&b.cards(false,"p").size()==4); b.forgetIsland("i1"); ok("island gone",b.cards(true,"i1").isEmpty()&&b.firstVisit("v","i1"));
  Files.writeString(f,"{broken"); CardStore c=new CardStore(f,t->t); try{c.load();System.out.println("no error?");}catch(Exception e){} c.save(false,"q",null,l("A","","",""),null,null); c.save(); ok("broken file kept",Files.list(d).anyMatch(x->x.toString().contains("broken"))&&c.cards(false,"q").size()==1);
  Path m=d.resolve("m.json"); CardStore k=new CardStore(m,t->t); k.save(true,"i",null,l("T","S","R"),"SPOOKY",null); k.save(true,"i",null,l("U","",""),"nonsense",null); k.save(false,"p",null,l("A","","",""),"LEAFY",null); k.save(false,"p",null,l("B","","",""),null,null);
  ok("mood and frame kept",k.cards(true,"i").get(0).mood==CardLook.Mood.SPOOKY&&k.cards(false,"p").get(0).frame==CardLook.Frame.LEAFY); ok("unknown = plain",k.cards(true,"i").get(1).mood==CardLook.Mood.NONE&&k.cards(false,"p").get(1).frame==CardLook.Frame.GOLDEN);
  k.save(); Files.writeString(m,Files.readString(m).replace("SPOOKY","FUTURE").replaceAll("\\s*\"frame\": \"GOLDEN\",","")); CardStore q2=new CardStore(m,t->t); q2.load(); ok("unknown or missing in the file = plain, cards stay",q2.cards(true,"i").size()==2&&q2.cards(true,"i").get(0).mood==CardLook.Mood.NONE&&q2.cards(false,"p").get(0).frame==CardLook.Frame.LEAFY&&q2.cards(false,"p").get(1).frame==CardLook.Frame.GOLDEN&&q2.cards(true,"i").get(0).lines.length==3);
  ok("roles too long",k.problem(true,l("T","","x".repeat(81))).contains("roles wanted")); ok("13 moods 6 frames",CardLook.Mood.values().length==13&&CardLook.Frame.values().length==6);
  // watch
  List<String> ev=new ArrayList<>(); CardStore w=new CardStore(d.resolve("w.json"),t->t); w.save(true,"i",null,l("T","","",""),null,null);
  CardWatch cw=new CardWatch(p->w.active(true,p),(p,i)->p.equals("own"),w::firstVisit,new CardWatch.Screen(){public void big(String p,String i,CardStore.Card x){ev.add("big "+p);}public void small(String p,String i,CardStore.Card x){ev.add("small "+p);}public void hide(String p){ev.add("hide "+p);}});
  Map<String,String> in=new HashMap<>(); in.put("v","i"); Map<String,String> out=new HashMap<>(); out.put("v",null); StringBuilder tl=new StringBuilder();
  for(long t=0;t<400;t++){ int n=ev.size(); cw.tick(t*1000+1,(t<50||t>=70&&t<100||t>=300)?in:out); if(ev.size()>n) tl.append(t).append(":").append(ev.subList(n,ev.size())).append(" "); } System.out.println(tl);
  ok("first 30 s, back = small, later 10 s",tl.toString().trim().equals("0:[big v] 30:[small v] 50:[hide v] 70:[small v] 100:[hide v] 300:[big v] 310:[small v]"));
  ev.clear(); cw.tick(1e9>0?1000000:0,Map.of("own","i")); ok("lives there: small only",ev.equals(List.of("small own"))); w.use(true,"i",null); cw.tick(1001000,Map.of("own","i")); ok("card taken away: hidden",ev.get(1).equals("hide own"));
  // links
  String g="https://cdn.discordapp.com/attachments/123456789012345678/123456789012345679/a.png?ex=1&is=2&hm=3";
  ok("good link",DiscordPicture.check(g,"")!=null&&DiscordPicture.check(g,"123456789012345678")!=null); ok("other channel",DiscordPicture.check(g,"999456789012345678")==null);
  for(String x:l(g.replace("https","http"),g.replace("discordapp.com","discordapp.com.evil.x"),g.replace("https://","https://a@"),g.replace(".com/",".com:81/"),"https://127.0.0.1/attachments/123456789012345678/123456789012345679/a.png",g.replace("/a.png","/../a.png"),"",null,"https://evil.x/#"+g)) ok("refused "+x,DiscordPicture.check(x,"")==null);
  HttpServer h=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0); byte[] big=new byte[9*1024*1024]; big[0]=(byte)0x89; Map<String,byte[]> r=Map.of("/ok",png(1000,400,"png"),"/jpg",png(300,900,"jpg"),"/big",big,"/txt","hello <html>".getBytes(),"/wide",png(6500,2,"png"),"/tiny",png(1,1,"png"));
  h.createContext("/",x->{byte[] o=r.get(x.getRequestURI().getPath()); if(o==null){ if(x.getRequestURI().getPath().equals("/redir")){x.getResponseHeaders().add("Location","/ok");x.sendResponseHeaders(302,-1);} else x.sendResponseHeaders(404,-1);} else {x.sendResponseHeaders(200,o.length);try{x.getResponseBody().write(o);}catch(IOException e){}} x.close();}); h.start(); String u="http://127.0.0.1:"+h.getAddress().getPort();
  for(String p:l("/ok","/jpg","/tiny")){var q=DiscordPicture.fetch(URI.create(u+p),""); ok("loads "+p,q.problem()==null&&q.image().getWidth()==320&&q.image().getHeight()==240);}
  for(String p:l("/big","/txt","/wide","/redir","/gone")) System.out.println("     "+p+" -> "+DiscordPicture.fetch(URI.create(u+p),"").problem()); h.stop(0); } }
