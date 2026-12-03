package vn.ghiam.cuocgoi;
import android.content.*;import org.json.*;import java.text.Normalizer;import java.util.*;
final class CallerRules {
 static String normalize(String name){if(name==null)return "";String n=Normalizer.normalize(name,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).replace('đ','d');if(n.matches("[+()0-9 .-]+"))return n.replaceAll("[^0-9]","");return n.trim().replaceAll("\\s+"," ");}
 static boolean matches(String rule,String identity){String key=normalize(identity);if(key.isEmpty())return false;for(String alias:rule.split("[;\\n]"))if(normalize(alias).equals(key))return true;return false;}
 static boolean allowed(int mode,boolean unknownAllowed,List<String> rules,String name){if(mode==0)return true;if(normalize(name).isEmpty())return mode==2&&unknownAllowed;boolean match=false;for(String rule:rules)if(matches(rule,name)){match=true;break;}return mode==1?match:!match;}
 static String ruleKey(String line){try{byte[] h=java.security.MessageDigest.getInstance("SHA-256").digest(line.getBytes("UTF-8"));StringBuilder b=new StringBuilder("caller_rule_");for(byte v:h)b.append(String.format(java.util.Locale.ROOT,"%02x",v&255));return b.toString();}catch(Exception e){throw new IllegalStateException(e);}}
 static List<String> allEntries(Context c){String raw=c.getSharedPreferences("recorder",0).getString("caller_rules","");List<String> result=new ArrayList<>();for(String line:raw.split("\\n"))if(!line.trim().isEmpty())result.add(line.trim());return result;}
 static List<String> entries(Context c){List<String> active=new ArrayList<>();for(String line:allEntries(c))if(c.getSharedPreferences("recorder",0).getBoolean(ruleKey(line),true))active.add(line);return active;}
 static boolean allowed(Context c,String pkg){android.content.SharedPreferences p=c.getSharedPreferences("recorder",0);return allowed(p.getInt("caller_filter",0),p.getBoolean("caller_unknown",false),entries(c),CallerNotices.identity(pkg));}
}
