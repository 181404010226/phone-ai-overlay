package com.phoneaioverlay.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Loads bundled S19 official item icons & champion portraits via pure-ASCII WebP filenames
 * mapped by UTF-8 assets/icons/index.json (100% immune to Windows/aapt2 locale issues!).
 */
public final class IconLoader {
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(128);
    private static final Map<String, String> ALIAS = new HashMap<>();
    private static final Map<String, String> ITEM_MAP = new HashMap<>();
    private static final Map<String, String> CHAMP_MAP = new HashMap<>();
    private static boolean indexLoaded = false;

    static {
        ALIAS.put("烈娜塔", "烈娜塔·戈拉斯克");
        ALIAS.put("男枪", "格雷福斯");
        ALIAS.put("猴子", "孙悟空");
        ALIAS.put("悟空", "孙悟空");
        ALIAS.put("牛头", "阿利斯塔");
        ALIAS.put("天使", "凯尔");
        ALIAS.put("龙女", "希瓦娜");
        ALIAS.put("小炮", "崔丝塔娜");
        ALIAS.put("ez", "伊泽瑞尔");
        ALIAS.put("EZ", "伊泽瑞尔");
        ALIAS.put("vn", "薇恩");
        ALIAS.put("VN", "薇恩");
        ALIAS.put("马尔扎哈", "玛尔扎哈");
        ALIAS.put("乌鸦", "斯维因");
        ALIAS.put("狗头", "内瑟斯");
        ALIAS.put("鳄鱼", "雷克顿");
        ALIAS.put("武器", "贾克斯");
        ALIAS.put("青钢影", "卡蜜尔");
        ALIAS.put("死歌", "卡尔萨斯");
        ALIAS.put("寡妇", "伊芙琳");
        ALIAS.put("蜘蛛", "伊莉丝");
        ALIAS.put("木木", "阿木木");
        ALIAS.put("腕豪", "瑟提");
        ALIAS.put("宝石", "塔里克");
        ALIAS.put("酒桶", "古拉加斯");
    }

    private IconLoader() {}

    private static synchronized void ensureIndex(Context ctx) {
        if (indexLoaded) return;
        indexLoaded = true;
        try (InputStream is = ctx.getAssets().open("icons/index.json")) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
            JSONObject root = new JSONObject(baos.toString("UTF-8"));
            JSONObject items = root.optJSONObject("items");
            if (items != null) {
                Iterator<String> it = items.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    ITEM_MAP.put(k.toLowerCase(), items.optString(k));
                }
            }
            JSONObject champs = root.optJSONObject("champs");
            if (champs != null) {
                Iterator<String> it = champs.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    CHAMP_MAP.put(k, champs.optString(k));
                }
            }
        } catch (Exception ignored) {}
    }

    public static Bitmap loadItem(Context ctx, String itemId) {
        if (itemId == null || itemId.isEmpty()) return null;
        ensureIndex(ctx);
        String k = itemId.trim().toLowerCase();
        String cacheKey = "item:" + k;
        Bitmap hit = CACHE.get(cacheKey);
        if (hit != null) return hit;
        String rel = ITEM_MAP.get(k);
        if (rel == null) rel = "items/" + k + ".webp";
        Bitmap bmp = decodeAsset(ctx.getAssets(), "icons/" + rel);
        if (bmp != null) CACHE.put(cacheKey, bmp);
        return bmp;
    }

    public static Bitmap loadChampion(Context ctx, String rawName) {
        if (rawName == null || rawName.isEmpty()) return null;
        ensureIndex(ctx);
        String name = rawName.trim();
        if (ALIAS.containsKey(name)) name = ALIAS.get(name);
        String cacheKey = "champ:" + name;
        Bitmap hit = CACHE.get(cacheKey);
        if (hit != null) return hit;
        String rel = CHAMP_MAP.get(name);
        if (rel == null) return null;
        Bitmap bmp = decodeAsset(ctx.getAssets(), "icons/" + rel);
        if (bmp != null) CACHE.put(cacheKey, bmp);
        return bmp;
    }

    private static Bitmap decodeAsset(AssetManager am, String path) {
        try (InputStream is = am.open(path)) {
            return BitmapFactory.decodeStream(is);
        } catch (Exception ignored) {
            return null;
        }
    }
}
