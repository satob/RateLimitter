# RateLimitter
nftablesのlimit rateのような単位時間内でのアクセス数制限（流量制御）を行うクラスの実装です。

- 流量制御の単位は単なる文字列で指定するので、IPアドレス単位、IPアドレス＋ポート番号単位、ユーザID単位など、好きな単位での流量制御を行えます。
- インスタンスごとに最大アクセス数を別々に指定できます。A機能は最大で5分に1回、B機能は最大で1分に1回……といった指定も容易に行なえます。

## 時刻の前提

`allowAccess()` の第2引数は、呼び出し順に非減少であることを前提としています。
通常のアプリケーションサーバでは NTP を slew で調整するため、定常運用では `System.currentTimeMillis()` を単調増加とみなせます。
大きな時刻補正、VM のサスペンド復帰、手動の時刻変更では step が起こり得ます。

複数スレッドから同時に呼び出す場合、時刻の読み取りは `allowAccess()` のロック取得前に実行されます。
スレッドの実行順が入れ替わると、引数の時刻も入れ替わります。
このライブラリは上限超過を避けるため、直前までに処理した最大時刻より古い呼び出しを拒否します。
拒否された呼び出しは、新しい時刻で再試行してください。
時計が巻き戻った場合も、時計が最大時刻に追いつくまでアクセスは拒否されます。

## How to use

### A. Spring Web MVCのRestControllerクラスでリクエスト送信元IPアドレス単位の流量制御を行う場合

- コンストラクタで流量を指定しない場合、デフォルトの流量（最大10回/分）になります。
- ここではインスタンスを`static`変数に保持しています。これはリクエストの処理終了後もRateLimitterのインスタンスを保持する必要があるためです。
  `@Scope("request")`の場合、`static`は必須です。デフォルトのスコープ（`@Scope("singleton")`）の場合は`static`がなくても機能します。

``` java
@RestController
public class HelloController {
    private static RateLimitter limitter = new RateLimitter();

    @Autowired
    HttpServletRequest request;

    @GetMapping("/")
    public String index() {
        if (!limitter.allowAccess(request.getRemoteAddr(), System.currentTimeMillis())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        // DO BUSINESS LOGIC
    }
}
```


### B. Spring Web MVCのRestControllerクラスでリクエスト送信元IPアドレス＋ポート番号単位の流量制御を行う場合

- CGNなどを考慮して、リクエスト送信元IPアドレス＋ポート番号単位の流量制御を行う場合の例です。
  流量制御のキーは単なる文字列なので、キーにポート番号を含めれば実現できます。

``` java
@RestController
public class HelloController {
    private static RateLimitter limitter = new RateLimitter();

    @Autowired
    HttpServletRequest request;

    @GetMapping("/")
    public String index() {
        if (!limitter.allowAccess(request.getRemoteAddr() + ":" + request.getRemotePort(), System.currentTimeMillis())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        // DO BUSINESS LOGIC
    }
}
```


### C. クラスごとに流量を変えたい場合

- コンストラクタで流量を指定できます。
- TODO: RateLimitterをSpringのBeanとして定義して、流量制御の単位を設定ファイル（`ApplicationContext.xml`）から指定する例を追加したい。

``` java
@RestController
public class HelloController {
    private static RateLimitter limitter = new RateLimitter(60*1000, 1);

    @Autowired
    HttpServletRequest request;

    @GetMapping("/")
    public String index() {
        if (!limitter.allowAccess(request.getRemoteAddr(), System.currentTimeMillis())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        // DO BUSINESS LOGIC
    }
}
```

``` java
@RestController
public class GoodbyeController {
    private static RateLimitter limitter = new RateLimitter(60*1000, 3);

    @Autowired
    HttpServletRequest request;

    @GetMapping("/")
    public String index() {
        if (!limitter.allowAccess(request.getRemoteAddr(), System.currentTimeMillis())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }
        // DO BUSINESS LOGIC
    }
}
```



