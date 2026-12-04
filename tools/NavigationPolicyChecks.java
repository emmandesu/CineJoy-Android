package pk.cinejoy.app;

/** Standalone regression checks; no test runner or Android device required. */
public final class NavigationPolicyChecks {
    private static int count;
    private static void expect(boolean actual, boolean expected, String label) {
        count++;
        if (actual != expected) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        String[] accepted={"https://cinejoy.pk/","https://www.cinejoy.pk/movies","https://CINEJOY.PK:443/settings","https://cinejoy.pk/search/hello%20world?q=a#results"};
        for(String url:accepted)expect(NavigationPolicy.trusted(url),true,"trusted "+url);
        String[] rejected={"http://cinejoy.pk/","file:///cinejoy.pk/","javascript:alert(1)","https://cinejoy.pk.evil.example/","https://evil.example/cinejoy.pk","https://cinejoy.pk@evil.example/","https://user@cinejoy.pk/","https://cinejoy.pk:8443/","//cinejoy.pk/","https://cinejoy.pk\\@evil.example/","",null};
        for(String url:rejected)expect(NavigationPolicy.trusted(url),false,"untrusted "+url);
        String[] invalidPaths={"https://cinejoy.pk/../secret","https://cinejoy.pk/%2e%2e/secret","https://cinejoy.pk/a/./b","https://cinejoy.pk/a%5cb","https://cinejoy.pk/a%00b"};
        for(String url:invalidPaths)expect(NavigationPolicy.path(url)==null,true,"unsafe path "+url);
        String[] pages={"/","/movies","/connect/trakt","/connect/simkl","/series/","/search","/search/signal","/movie/123","/series/123","/settings","/settings/player","/lists","/lists/discover","/list/favourites","/continue-watching","/shorts","/provider/8","/person/1","/category/movie/popular","/watch/movie/123","/watch/tv/123/1/2"};
        for(String p:pages)expect(NavigationPolicy.page(p),true,"page "+p);
        String[] remote={"/api/catalogue","/api/auth/callback","/service-worker.js","/_app/version.json","/_app/immutable/entry/app.js","/movie/123/__data.json","/watch/tv/123","/unknown",null};
        for(String p:remote)expect(NavigationPolicy.page(p),false,"network route "+p);
        expect("/".equals(NavigationPolicy.path("https://cinejoy.pk")),true,"empty path");
        expect("/search/hello world".equals(NavigationPolicy.path("https://cinejoy.pk/search/hello%20world?q=x#y")),true,"decoded path without query");
        System.out.println("PASS: "+count+" navigation boundary checks");
    }
}
