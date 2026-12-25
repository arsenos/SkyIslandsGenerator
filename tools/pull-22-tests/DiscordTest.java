// Pull #22: every line it prints must start with "ok". How to run: tools/pull-22-tests/README.md
package com.skyislands.social;
import com.google.gson.*; import com.sun.net.httpserver.*; import java.net.*; import java.net.http.HttpClient; import java.nio.file.*; import java.util.*; import java.util.regex.*; import java.nio.charset.StandardCharsets;
public class DiscordTest { static Map<String,String> msgs=new LinkedHashMap<>(); static int posts,patches,mode; static String only=""; static List<String> logs=new ArrayList<>();
 static void ok(String n,boolean b){ System.out.println((b?"ok   ":"FAIL ")+n); }
 static long in(String ch){ return msgs.keySet().stream().filter(k->k.startsWith(ch)).count(); }
 public static void main(String[] a) throws Exception { if(a.length>0){ JsonObject o=new JsonObject(); JsonObject src=JsonParser.parseString(new String(DiscordTest.class.getResourceAsStream("/discord-features.json").readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject(); for(String l:FeaturePosts.LANGS){ JsonArray x=new JsonArray(); FeaturePosts.messages(src,l).values().forEach(m->x.add(m.getAsJsonArray("embeds").get(0))); o.add(l,x);} Files.writeString(Path.of(a[0]),o.toString()); return; } /*dump*/ HttpServer s=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  s.createContext("/",x->{ String b=new String(x.getRequestBody().readAllBytes(),StandardCharsets.UTF_8); String p=x.getRequestURI().getPath(); String ch=p.contains("/1/")?"E":"F"; int c; String out; boolean hit=only.isEmpty()||only.equals(ch);
   if(mode==401&&hit){c=401;out="{\"code\":0}";} else if(mode==429){mode=0;c=429;out="{\"retry_after\":0.05}";} else if(mode==500){c=500;out="oops";} else if(mode==1&&hit){x.close();return;}
   else if(x.getRequestMethod().equals("POST")){posts++; String id=""+(100+posts); msgs.put(ch+id,b); c=200; out="{\"id\":\""+id+"\"}";}
   else { String id=ch+p.substring(p.lastIndexOf('/')+1); if(msgs.containsKey(id)){patches++;msgs.put(id,b);c=200;out="{}";} else {c=404;out="{\"code\":10008}";} }
   byte[] o=out.getBytes(); x.sendResponseHeaders(c,o.length); x.getResponseBody().write(o); x.close(); }); s.start();
  String base="http://127.0.0.1:"+s.getAddress().getPort()+"/api/webhooks/"; String E=base+"1/SECRETEN", F=base+"2/SECRETFR"; Path d=Files.createTempDirectory("fp"); Path f=d.resolve("discord-features-link.json");
  String js=new String(DiscordTest.class.getResourceAsStream("/discord-features.json").readAllBytes(),StandardCharsets.UTF_8); JsonObject jo=JsonParser.parseString(js).getAsJsonObject();
  FeaturePosts fp=new FeaturePosts(f,logs::add,Pattern.compile("http://127.*"),1);
  ok("no link: nothing sent, file made with both settings",fp.sync(js)==0&&posts==0&&Files.readString(f).contains("webhook_en")&&Files.readString(f).contains("webhook_fr"));
  int n=FeaturePosts.messages(jo,"en").size();
  Files.writeString(f,Files.readString(f).replace("\"webhook_en\": \"\"","\"webhook_en\": \""+E+"\""));
  ok("only the English link: "+n+" posts, all in the English channel",fp.sync(js)==n&&in("E")==n&&in("F")==0);
  Files.writeString(f,Files.readString(f).replace("\"webhook_fr\": \"\"","\"webhook_fr\": \""+F+"\""));
  ok("French link added: only French posts are new",fp.sync(js)==n&&in("E")==n&&in("F")==n&&patches==0);
  String t0=jo.getAsJsonArray("categories").get(0).getAsJsonObject().getAsJsonObject("fr").get("title").getAsString(), e0=jo.getAsJsonArray("categories").get(0).getAsJsonObject().getAsJsonObject("en").get("title").getAsString();
  ok("one language per post, one block each",msgs.entrySet().stream().allMatch(m->JsonParser.parseString(m.getValue()).getAsJsonObject().getAsJsonArray("embeds").size()==1)&&msgs.entrySet().stream().noneMatch(m->m.getKey().startsWith("E")&&m.getValue().contains("\""+t0+"\""))&&msgs.entrySet().stream().noneMatch(m->m.getKey().startsWith("F")&&m.getValue().contains("\""+e0+"\"")));
  ok("next start sends nothing",fp.sync(js)==0&&posts==2*n&&patches==0);
  JsonObject c2=JsonParser.parseString(js).getAsJsonObject(); c2.getAsJsonArray("categories").get(2).getAsJsonObject().getAsJsonArray("lines").get(0).getAsJsonObject().getAsJsonObject("fr").addProperty("text","TEXTE CHANGE"); String js2=c2.toString();
  ok("French text changed: one French edit, English untouched",fp.sync(js2)==1&&patches==1&&posts==2*n&&msgs.entrySet().stream().filter(m->m.getValue().contains("TEXTE CHANGE")).allMatch(m->m.getKey().startsWith("F")));
  fp.sync(js); String gone=msgs.keySet().iterator().next(); msgs.remove(gone); ok("deleted post comes back once",fp.sync(js)==0); 
  String js3=js.replace("\"name\": \"Island menu\"","\"name\": \"Changed line\""); int p1=posts; ok("...when its text changes",fp.sync(js3)==1&&posts==p1+1&&in("E")==n); fp.sync(js);
  mode=429; ok("too fast: waits and goes on",fp.sync(js3)==1); fp.sync(js);
  Files.writeString(f,"{\"webhook_en\":\""+E+"\",\"webhook_fr\":\""+F+"\"}"); msgs.clear(); mode=401; only="E"; ok("English refused: French still goes",fp.sync(js)==n&&in("F")==n&&in("E")==0); mode=1; ok("English connection breaks: said, no crash",fp.sync(js)==0&&logs.get(logs.size()-1).contains("(en) could not be updated")); mode=0; only=""; ok("next start posts English only",fp.sync(js)==n&&in("E")==n&&in("F")==n);
  Files.writeString(f,"{\"webhook_en\":\""+E+"\"}"); mode=500; int q=posts; fp.sync(js); ok("server error on a new post: not sent twice",posts==q); mode=0;
  new FeaturePosts(f,logs::add).sync(js); ok("wrong kind of link refused",logs.get(logs.size()-1).contains("isn't a Discord webhook"));
  Files.write(f,new byte[374]); int lg=logs.size(); FeaturePosts fz=new FeaturePosts(f,logs::add,Pattern.compile("http://127.*"),1); int sentZ=-1; try{ sentZ=fz.sync(js); }catch(Exception ex){ sentZ=-2; }
  ok("damaged state file (zeros, as after the cut-off): no crash, set aside, nothing sent",sentZ==0&&Files.exists(f.resolveSibling(f.getFileName()+".damaged"))&&Files.readString(f).contains("webhook_en")&&logs.size()>lg&&logs.get(logs.size()-1).contains("can't be read"));
  ok("real link kind accepted",FeaturePosts.WEBHOOK.matcher("https://discord.com/api/webhooks/1234567890/abc_DEF-1").matches()&&!FeaturePosts.WEBHOOK.matcher("https://discord.com.evil.x/api/webhooks/1/a").matches());
  ok("no secret in log",logs.stream().noneMatch(l->l.contains("SECRET")));
  int max=0; for(String l:FeaturePosts.LANGS) for(JsonObject m:FeaturePosts.messages(jo,l).values()) max=Math.max(max,m.getAsJsonArray("embeds").get(0).getAsJsonObject().get("description").getAsString().length()); ok("longest post "+max+" of 4096",max<4096); s.stop(0);
  String x="https://e",y="https://f";
  ok("news, only English link: English only, never both",DiscordNews.plan(x,"","0.13.0","","0.14.0").equals(List.of(new DiscordNews.Target(x,false,0)))); ok("news, already posted: nothing",DiscordNews.plan(x,"","0.14.0","","0.14.0").isEmpty());
  ok("news, two links: one language each",DiscordNews.plan(x,y,"","","0.14.0").equals(List.of(new DiscordNews.Target(x,false,0),new DiscordNews.Target(y,true,0)))); ok("news, French failed last time: French only",DiscordNews.plan(x,y,"0.14.0","0.13.0","0.14.0").equals(List.of(new DiscordNews.Target(y,true,0))));
  ok("news, only French link: French only",DiscordNews.plan("",y,"","","0.14.0").equals(List.of(new DiscordNews.Target(y,true,0)))); ok("news, no links",DiscordNews.plan("",null,"","","0.14.0").isEmpty());
  ok("news, stopped after 2 messages: goes on from there",DiscordNews.plan(x,y,DiscordNews.partly("0.14.0",2),"0.13.0+4","0.14.0").equals(List.of(new DiscordNews.Target(x,false,2),new DiscordNews.Target(y,true,0))));
  // sending: too fast in the middle, then a refusal, then the next start
  List<String> got=new ArrayList<>(); int[] answer={200}; HttpServer h=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  h.createContext("/",w->{ String b=JsonParser.parseString(new String(w.getRequestBody().readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject().get("content").getAsString(); int c=answer[0]; if(c==429)answer[0]=200; if(c==200)got.add(b); if(c==200&&got.size()==2&&b.equals("b"))answer[0]=503; byte[] o=(c==429?"{\"retry_after\":0.05}":"{}").getBytes(); w.sendResponseHeaders(c,o.length); w.getResponseBody().write(o); w.close(); }); h.start();
  HttpClient hc=HttpClient.newHttpClient(); String u="http://127.0.0.1:"+h.getAddress().getPort()+"/n"; int[] at={0}; answer[0]=429;
  ok("news: waits when too fast, stops at a refusal",DiscordNews.send(hc,u,List.of("a","b","c"),0,1,k->at[0]=k)==503&&got.equals(List.of("a","b"))&&at[0]==2);
  answer[0]=200; ok("news: next start sends only the rest, no doubles",DiscordNews.send(hc,u,List.of("a","b","c"),at[0],1,k->at[0]=k)==200&&got.equals(List.of("a","b","c"))&&at[0]==3); h.stop(0); } }
