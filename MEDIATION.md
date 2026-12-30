# AdMob Mediation cho ahidoSdk

Mỗi lần tải, ứng dụng chọn **một ad unit ID của AdMob** đúng định dạng. Google Mobile Ads Next-Gen (GMA) và AdMob thực hiện đấu giá, xếp thứ tự nguồn và gọi adapter theo cấu hình trên máy chủ. Cài adapter chỉ giúp ứng dụng giao tiếp với mạng. Để có quảng cáo thật cần tạo liên kết với đối tác và lưu mapping trong AdMob.

## Cách chọn quảng cáo

| Chế độ | Thiết lập nguồn bên thứ ba trong AdMob | Khi có yêu cầu |
| --- | --- | --- |
| `BIDDING` | Thêm đối tác vào Bidding | Các nguồn đủ điều kiện có thể trả giá đồng thời cho lượt hiển thị. AdMob chọn giá hợp lệ cao nhất. Mạng không trả giá kịp sẽ không tham gia quyết định đó. |
| `WATERFALL` | Thêm nguồn vào Waterfall và đặt eCPM hoặc bật tối ưu | AdMob xếp nguồn theo eCPM thủ công hoặc ước tính. Nếu một nguồn không có quảng cáo, lỗi hay quá hạn, chuỗi có thể tiếp tục sang nguồn kế tiếp. Dừng khi tải được quảng cáo hoặc hết nguồn. |
| `HYBRID` | Thêm cả Bidding và Waterfall trong cùng nhóm | AdMob chèn giá thắng đấu giá vào waterfall theo eCPM. Nguồn waterfall có eCPM cao hơn vẫn có cơ hội được gọi trước. Nếu không có bid hợp lệ, các nguồn waterfall vẫn có thể phục vụ. |

**Ví dụ hybrid.** Giả sử giá thắng là 6 USD cho 1.000 lượt hiển thị. Hai nguồn waterfall có eCPM 8 và 4 USD. Thứ tự dự kiến là 8 → 6 → 4. Nếu nguồn 8 có quảng cáo thì dừng ở đó. Nếu nguồn 8 không có, lượt tiếp theo thuộc về nguồn bid 6. Các số 8 và 4 chỉ dùng để xếp hạng, không bảo đảm doanh thu. `onAdPaid` cung cấp dữ liệu sau khi có sự kiện trả phí, không thể dùng làm giá dự thầu.

Xem [cơ chế đấu giá của AdMob](https://support.google.com/admob/answer/9360574?hl=en) và [hướng dẫn mediation](https://support.google.com/admob/answer/13420272?hl=en).

## Adapter và mapping

Giữ GMA Next-Gen 1.7.0 của dự án. Dùng bản phát hành ngay trước bản mới nhất ghi trong từng hướng dẫn khi tích hợp, bỏ qua bản thử nghiệm và mục đang phát triển. [Version catalog](gradle/libs.versions.toml) cố định phiên bản adapter. Cột SDK là phiên bản đối tác do adapter khai báo hoặc yêu cầu. Các liên kết dưới đây dẫn tới hướng dẫn và lịch sử phiên bản của Google.

| Mạng | Adapter `com.google.ads.mediation` | SDK | Chế độ theo mạng | Dữ liệu mapping trên AdMob |
| --- | --- | --- | --- | --- |
| [AppLovin](https://developers.google.com/admob/android/next-gen/mediation/applovin) | `applovin:13.7.0.0` | 13.7.0 | Cả hai | SDK Key. Waterfall thêm Bundle ID và Zone ID |
| [Liftoff Monetize / Vungle](https://developers.google.com/admob/android/next-gen/mediation/liftoff-monetize) | `vungle:7.8.0.0` | 7.8.0 | Cả hai | Application ID, Placement Reference ID |
| [Pangle](https://developers.google.com/admob/android/next-gen/mediation/pangle) | `pangle:8.4.0.6.0` | 8.4.0.6 | Cả hai | App ID, Ad Placement ID |
| [DT Exchange / Fyber](https://developers.google.com/admob/android/next-gen/mediation/dt-exchange) | `fyber:8.5.0.0` | 8.5.0 | Cả hai | Application ID, Placement ID |
| [Meta Audience Network](https://developers.google.com/admob/android/next-gen/mediation/meta) | `facebook:6.22.0.1` | 6.22.0 | Bidding | Placement ID |
| [Mintegral](https://developers.google.com/admob/android/next-gen/mediation/mintegral) | `mintegral:17.2.21.0` | 17.2.21 | Cả hai | App Key, App ID, Placement ID, Ad Unit ID |
| [Unity Ads](https://developers.google.com/admob/android/next-gen/mediation/unity) | `unity:4.21.0.0` | 4.21.0 | Bidding | Game ID, Placement ID |

- Kiểm tra định dạng và quốc gia trong từng hướng dẫn. DT ghi rõ bidding cho banner, interstitial và rewarded từ adapter 8.3.7.0. Với AppLovin, banner chỉ dùng waterfall 320×50 hoặc 728×90. Bỏ qua App Open waterfall của AppLovin vì còn là closed beta.
- Pangle có nguồn bidding US, KR và ROW riêng. Chọn ROW cho Việt Nam. Pangle US không hỗ trợ bidding cho banner, native và app open. Meta Native cần `MediaView` hoặc dùng placement Native Banner tương ứng.
- SDK Unity được khai báo riêng theo hướng dẫn. Meta Audience Network khác với Facebook Core dùng để tracking. Tích hợp này không sử dụng Squeezeback beta.

## Thiết lập

1. Dùng module `:ahidosdk` hoặc bản Maven xuất từ mã này. Nếu tích hợp vào dự án khác, sao chép hai kho Pangle và Mintegral và phần loại bỏ GMA cũ trong [README](README.md#setup). Một AAR chép tay không mang theo các dependency. Xem [hướng dẫn chuyển sang Next-Gen](https://developers.google.com/admob/android/next-gen/migration).
2. Tạo app và placement đúng package, nền tảng Android, định dạng ở từng đối tác. Hoàn tất thỏa thuận bidding nếu có. Cập nhật app-ads.txt và cấu hình đối tác trong Privacy & messaging. Không đưa report key, consumer secret hoặc khóa quản trị vào APK.
3. Trong AdMob → Mediation, tạo nhóm theo định dạng, Android, khu vực và ad unit. Chọn nguồn, nhập mapping, đặt eCPM cho waterfall rồi lưu. Kiểm tra mức ưu tiên khi nhiều nhóm trùng điều kiện. Để so sánh ba chế độ ở cùng một vị trí, tạo ba ID với ba cấu hình riêng. Nếu chỉ chạy hybrid thì một ID là đủ.
4. Dùng AdMob App ID có dấu `~` trong manifest. Thu thập consent qua `AhidoSdk.consent.gatherConsent` và kiểm tra tín hiệu riêng từng đối tác theo hướng dẫn trong bảng. `canRequestAds` không đại diện cho sự đồng ý cá nhân hóa của từng mạng. Ahido đợi callback khởi tạo GMA trước khi tải. Không gọi khởi tạo từng mạng song song với GMA.
5. Kiểm tra lại điều kiện đối tượng người dùng, tín hiệu quyền riêng tư và quy tắc R8 của từng mạng trước khi phát hành. Ví dụ, AppLovin có giới hạn với ứng dụng dành cho trẻ em.

## Gọi SDK

Các API cũ nhận trực tiếp ad unit ID có dấu `/`. Khi cần chọn chế độ trong app, dùng cùng một `MediationPlacement` cho một vị trí và một định dạng. Thay ID minh họa bằng ID của chính ứng dụng.

```kotlin
import com.ahido.sdk.AhidoSdk
import com.ahido.sdk.ads.MediationMode
import com.ahido.sdk.ads.MediationPlacement

val interstitial = MediationPlacement(
    bidding = "INTERSTITIAL_BIDDING_ID",
    waterfall = "INTERSTITIAL_WATERFALL_ID",
    hybrid = "INTERSTITIAL_HYBRID_ID"
)
val unit = interstitial.adUnitId(MediationMode.HYBRID)
AhidoSdk.ads.loadAndShowInterstitial(this, unit, timeoutMs = 10_000L) {
    // Tiếp tục luồng ứng dụng sau khi đóng hoặc không hiện được quảng cáo.
}
```

- Có thể bỏ các chế độ không dùng. ID trống, trùng hoặc chế độ chưa khai báo sẽ gây `IllegalArgumentException`. Đọc `configuredModes` để biết các lựa chọn hợp lệ. Tên chế độ chọn ID ở máy khách. Chỉ dashboard AdMob quyết định nguồn của ID đó.
- Với rewarded, native, banner hoặc app open, tạo placement riêng rồi truyền kết quả `adUnitId(mode)` vào API của định dạng đó. Khi preload rồi show, lưu lại cùng ID. Cache chỉ trả quảng cáo khớp định dạng và ID.
- `loadAndShowInterstitial2F` và `loadAndShowRewarded2F` là dự phòng giữa hai ID. Khi chưa có cache, SDK thử high rồi mới tới low nếu tải thất bại và còn thời gian. Nếu đã có cache, ưu tiên high rồi low. Mỗi ID có thể đã chạy cả một nhóm mediation. Không cần gọi 2F để bật hybrid.
- `timeoutMs` giới hạn tổng thời gian chờ của hàm load-and-show. Hết hạn thì bỏ qua hiển thị. Request GMA có thể hoàn thành muộn và đưa quảng cáo vào cache cho lần sau. Timeout của từng nguồn do hệ thống mediation quản lý.

## Xác minh trên máy thử

Dùng đúng App ID và ad unit đã mapping, thêm thiết bị thử vào `AhidoAds.Config.testDeviceIds` và bật test mode ở từng đối tác. Trong app mẫu, đặt `TestAdIds.mediatedInterstitial` bằng placement ở trên để hiện nút theo từng chế độ. Các ID demo Google mặc định không kiểm tra được mediation bên thứ ba.

1. Sau khi khởi tạo, mở **Open Ad Inspector** trên app mẫu và kiểm tra danh sách adapter. Bật [single ad source testing](https://developers.google.com/admob/android/next-gen/ad-inspector) cho từng nguồn, khởi động lại app để tránh cache rồi yêu cầu quảng cáo thử. Tắt chế độ này khi kiểm tra toàn nhóm.
2. Khi `isDebug = true`, lọc Logcat bằng `AhidoMediation` để xem trạng thái khởi tạo, nguồn trả quảng cáo và lỗi. Có thể theo dõi từ Activity trước khi tải.

```kotlin
lifecycleScope.launch {
    AhidoSdk.ads.mediationReports.collect { report ->
        Log.d("AdsTest", "${report.format} / ${report.loadedSource} / ${report.errorCode}")
        report.sources.forEach { Log.d("AdsTest", it.toString()) }
    }
}
```

3. Theo [ResponseInfo của GMA](https://developers.google.com/admob/android/next-gen/response-info), danh sách nguồn theo thứ tự phản hồi có thể bao gồm cả nguồn chưa được gọi. Độ trễ 0 hoặc thiếu mã lỗi chưa đủ để xác định mạng thắng. Xem `loadedSource` và đối chiếu `responseId` khi có. Báo cáo phản ánh callback tải thực tế, kể cả callback muộn. Cache hit, request bị chặn trước khi tải và timeout phía ứng dụng không tạo callback GMA mới. Luồng không phát lại lịch sử. Đối chiếu doanh thu bằng sự kiện trả phí và báo cáo AdMob.
