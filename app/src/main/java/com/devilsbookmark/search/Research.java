package com.devilsbookmark.search;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.parser.Parser;

final class Research {
    private static final String UA="DevilsAI/0.1 (public RSS reader)";
    private static final int MAX_BYTES=750000;
    private static final Set<String> HOSTS=new HashSet<>(Arrays.asList("news.google.com","feeds.bbci.co.uk","indianexpress.com","www.indianexpress.com","www.bbc.com","www.bbc.co.uk","en.wikipedia.org"));
    private static URI safe(String raw) throws Exception {
        URI u=new URI(raw);
        if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||!HOSTS.contains(u.getHost().toLowerCase(Locale.ROOT))||u.getUserInfo()!=null||u.getPort()!=-1||u.getFragment()!=null)throw new IOException("URL not supported");
        return u;
    }
    private static String get(String raw) throws Exception {
        URI u=safe(raw);
        HttpURLConnection c=(HttpURLConnection)u.toURL().openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(2500);c.setReadTimeout(3000);
        c.setRequestProperty("User-Agent",UA);c.setRequestProperty("Accept","application/rss+xml, application/xml, text/xml, text/html, text/plain, application/json");
        try{
            if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];int n;
                while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted()||out.size()+n>MAX_BYTES)throw new IOException("Read limit");out.write(b,0,n);}
                return out.toString("UTF-8");
            }
        }finally{c.disconnect();}
    }
    private static String clip(String t,int n){t=t.replaceAll("\\s+"," ").trim();return t.substring(0,Math.min(n,t.length()));}
    private static String enc(String q)throws Exception{return URLEncoder.encode(q,"UTF-8");}
    private static String date(String t){
        try{return ZonedDateTime.parse(t,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toString();}catch(Exception ignored){}
        try{return OffsetDateTime.parse(t).toInstant().toString();}catch(Exception ignored){}
        try{return Instant.parse(t).toString();}catch(Exception ignored){}
        return "";
    }
    private static boolean publicLink(String u){try{URI x=new URI(u);return ("http".equals(x.getScheme())||"https".equals(x.getScheme()))&&x.getHost()!=null&&x.getUserInfo()==null;}catch(Exception e){return false;}}
    private static void feed(String url,String query,boolean publisher,List<JSONObject> rows)throws Exception{
        Document d=Jsoup.parse(get(url),"",Parser.xmlParser());
        String[] words=query.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        for(Element item:d.select("item")){
            if(rows.size()>=14)break;
            String title=clip(item.select("title").text(),200),link=item.select("link").text().trim(),dt=date(item.select("pubDate").text());
            if(title.isEmpty()||!publicLink(link)||dt.isEmpty())continue;
            String summary=clip(Jsoup.parse(item.select("description").text()).text(),1000);
            if(publisher){
                boolean relevant=false;
                for(String w:words)if(w.length()>3&&!Arrays.asList("today","latest","news","what","about","tell","headlines","india","world","current").contains(w)&&(title+" "+summary).toLowerCase(Locale.ROOT).contains(w)){relevant=true;break;}
                boolean broad=query.matches("(?i).*(india|world|kolkata|west bengal).*")&&!query.matches("(?i).*(announc|declar|chief minister|attack|company|share price).*");
                if(!relevant&&!broad)continue;
            }
            JSONObject r=new JSONObject().put("title",title).put("url",link).put("published_date",dt)
                .put("source",publisher?"publisher-rss":"android-news-rss")
                .put("content",publisher&&summary.length()>60?"Publisher RSS summary: "+summary:"Google News RSS headline only. Article body not retrieved.");
            if(rows.stream().noneMatch(x->x.optString("url").equals(link)))rows.add(r);
        }
    }
    private static boolean article(URI u){
        String h=u.getHost(),p=u.getPath();
        return h!=null&&p!=null&&((h.equals("indianexpress.com")||h.equals("www.indianexpress.com"))&&p.startsWith("/article/")||(h.equals("www.bbc.com")||h.equals("www.bbc.co.uk"))&&p.matches("/news/(articles/[^/]+|[^/]+-[0-9]+)/?"));
    }
    private static boolean robotsPermit(String policy,String path){
        // Conservative: refuse all declared crawl delays and any matching disallow.
        if(policy.toLowerCase(Locale.ROOT).contains("crawl-delay"))return false;
        for(String raw:policy.split("\\r?\\n")){
            String line=raw.split("#",2)[0].trim();int i=line.indexOf(':');
            if(i<0||!line.substring(0,i).trim().equalsIgnoreCase("disallow"))continue;
            String rule=line.substring(i+1).trim();if(rule.isEmpty())continue;
            boolean end=rule.endsWith("$");if(end)rule=rule.substring(0,rule.length()-1);
            StringBuilder regex=new StringBuilder("^");for(String part:rule.split("\\*",-1)){if(regex.length()>1)regex.append(".*");regex.append(Pattern.quote(part));}
            if(end)regex.append("$");
            if(Pattern.compile(regex.toString()).matcher(path).find())return false;
        }return true;
    }
    private static void enrich(JSONObject row)throws Exception{
        URI u=safe(row.optString("url"));
        if(!article(u))return;
        String origin=u.getScheme()+"://"+u.getHost();
        if(!robotsPermit(get(origin+"/robots.txt"),u.getPath()))return;
        Document doc=Jsoup.parse(get(origin+u.getRawPath()));
        if(doc.html().matches("(?is).*isAccessibleForFree[\"']?\\s*:\\s*(false|\"false\").*")||!doc.select("[class*=paywall], [class*=subscriber-only], [class*=premium-content]").isEmpty())return;
        Element article=doc.selectFirst("article");if(article==null)return;
        article.select("script,style,nav,aside,header,footer,figure,noscript").remove();
        StringBuilder content=new StringBuilder();int count=0;
        for(Element p:article.select("p")){String t=p.text();if(t.length()<55)continue;content.append(t).append(" ");if(++count==3)break;}
        if(content.length()<100)return;
        row.put("content","Public article excerpt (not full article): "+clip(content.toString(),1000));
        row.put("source","publisher-article");
        Element meta=doc.selectFirst("meta[property=article:published_time]");
        if(meta!=null){String dt=date(meta.attr("content"));if(!dt.isEmpty())row.put("published_date",dt);}
    }
    static JSONArray search(String query,String kind,int days){
        List<JSONObject> rows=new ArrayList<>();
        long deadline=System.nanoTime()+12_000_000_000L;
        if(!kind.equals("general")||query.matches("(?i).*(news|latest|today|current|announc|what happened).*")){
            try{feed("https://news.google.com/rss/search?q="+enc(query+" when:"+Math.max(2,days)+"d")+"&hl=en-IN&gl=IN&ceid=IN:en",query,false,rows);}catch(Exception ignored){}
            if(System.nanoTime()<deadline){
                String q=query.toLowerCase(Locale.ROOT);
                String url=q.matches(".*(kolkata|west bengal).*")?"https://indianexpress.com/section/cities/kolkata/feed/":q.matches(".*(india|indian).*")?"https://indianexpress.com/section/india/feed/":"https://feeds.bbci.co.uk/news/world/rss.xml";
                try{feed(url,query,true,rows);}catch(Exception ignored){}
            }
            int opened=0;
            for(JSONObject r:rows){if(opened>=1||System.nanoTime()>deadline)break;try{if(article(safe(r.optString("url")))){opened++;enrich(r);}}catch(Exception ignored){}}
            rows.sort((a,b)->Boolean.compare(b.optString("source").startsWith("publisher"),a.optString("source").startsWith("publisher")));
        }else{
            try{
                JSONObject data=new JSONObject(get("https://en.wikipedia.org/w/api.php?action=query&list=search&format=json&utf8=1&srlimit=5&srsearch="+enc(query)));
                JSONArray found=data.getJSONObject("query").getJSONArray("search");
                for(int i=0;i<found.length();i++){
                    JSONObject f=found.getJSONObject(i);String title=f.getString("title");
                    rows.add(new JSONObject().put("title",clip(title,200)).put("url","https://en.wikipedia.org/?curid="+f.getLong("pageid")).put("content","Search result excerpt; article not opened. "+clip(Jsoup.parse(f.optString("snippet")).text(),600)).put("source","android-wikipedia"));
                }
            }catch(Exception ignored){}
        }
        JSONArray out=new JSONArray();for(int i=0;i<Math.min(8,rows.size());i++)out.put(rows.get(i));return out;
    }
}
