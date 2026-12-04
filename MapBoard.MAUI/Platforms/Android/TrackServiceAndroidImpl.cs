using Android.Content;
using Android.Locations;
using Android.OS;
using Android.Runtime;
using MapBoard.IO;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Services;
using Debug = System.Diagnostics.Debug;
using Location = Android.Locations.Location;

namespace MapBoard.Platforms.Android;

public class TrackServiceAndroidImpl : TrackService
{
    private readonly AndroidTrackLocationListener androidListener;
    private readonly GnssStatusCallback gnssStatusCallback;
    private readonly LocationManager manager;
    private readonly IMobileSettingsService settings;

    public TrackServiceAndroidImpl(Context context, IMapViewAccessor mapViewAccessor, IMobileSettingsService settings, IFolderPaths folderPaths)
        : base(mapViewAccessor, settings, folderPaths)
    {
        this.settings = settings;
        manager = context.GetSystemService(Context.LocationService) as LocationManager;
        gnssStatusCallback = new GnssStatusCallback(this);
        androidListener = new AndroidTrackLocationListener(this);
    }

    protected override void BeginListening()
    {
        List<string> available = new(manager.GetProviders(false) ?? Array.Empty<string>());
        List<string> enabled = new(manager.GetProviders(true) ?? Array.Empty<string>());

        // GetProviders 不会返回 fused（AOSP 明确排除），但多数设备允许按名字请求；
        // 用 IsProviderEnabled 探针把它补进候选，否则“融合定位”这一档永远选不到。
        if (TryIsProviderEnabled(LocationManager.FusedProvider))
        {
            available.Add(LocationManager.FusedProvider);
            enabled.Add(LocationManager.FusedProvider);
        }

        // 定位总开关关闭时 enabled 为空：不要直接判定设备没有定位服务，
        // Android 允许对已禁用的 provider 注册请求，用户打开定位后会恢复上报。
        string preferred = MobileLocationProviders.SelectPreferringEnabled(available, enabled)
            ?? throw new InvalidOperationException("当前设备没有可用的定位服务（GPS、融合定位与网络定位均不可用）。");

        // 不能只注册 selected 一个：部分 ROM（实测小米平板）的 fused 能被注册但不会回调，
        // 必须同时向融合/网络都注册，才能拿到位置。重复回调由 TrackService 的距离/时间间隔过滤。
        bool requested = false;
        foreach (string provider in new[] { preferred, LocationManager.GpsProvider, LocationManager.FusedProvider, LocationManager.NetworkProvider }.Distinct())
        {
            try
            {
                manager.RequestLocationUpdates(provider,
                    settings.TrackMinTimeSpan * 1000,
                    settings.TrackMinDistance,
                    androidListener);
                requested = true;
            }
            catch (Exception ex)
            {
                Debug.WriteLine($"轨迹记录请求定位提供者 {provider} 失败：{ex.Message}");
            }
        }

        if (!requested)
        {
            throw new InvalidOperationException("当前设备没有可用的定位服务（GPS、融合定位与网络定位均不可用）。");
        }

        // 没有 GPS 硬件的设备（Wi-Fi 平板）请求不到卫星状态，注册失败不影响轨迹记录
        try
        {
            manager.RegisterGnssStatusCallback(gnssStatusCallback, null);
        }
        catch (Exception ex)
        {
            Debug.WriteLine("注册 GNSS 状态回调失败：" + ex.Message);
        }
    }

    private bool TryIsProviderEnabled(string provider)
    {
        try
        {
            return manager.IsProviderEnabled(provider);
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"查询定位提供者 {provider} 状态失败：{ex.Message}");
            return false;
        }
    }

    protected override void EndListening()
    {
        try
        {
            manager.RemoveUpdates(androidListener);
        }
        catch (Exception ex)
        {
            Debug.WriteLine("停止轨迹定位监听失败：" + ex.Message);
        }

        try
        {
            manager.UnregisterGnssStatusCallback(gnssStatusCallback);
        }
        catch (Exception ex)
        {
            Debug.WriteLine("注销 GNSS 状态回调失败：" + ex.Message);
        }
    }
}

public class AndroidTrackLocationListener(TrackService trackService) : Java.Lang.Object, ILocationListener
{
    public TrackService TrackService { get; } = trackService;

    public async void OnLocationChanged(Location location)
    {
        Debug.WriteLine("Android Track Location Listener Changed");
        Debug.Assert(TrackService != null);

        await TrackService.UpdateLocationAsync(new Microsoft.Maui.Devices.Sensors.Location()
        {
            Longitude = location.Longitude,
            Latitude = location.Latitude,
            Altitude = location.HasAltitude ? location.Altitude : null,
            Accuracy = location.HasAccuracy ? location.Accuracy : null,
            VerticalAccuracy = location.HasVerticalAccuracy ? location.VerticalAccuracyMeters : null,
            Course = location.HasBearing ? location.Bearing : null,
            Speed = location.HasSpeed ? location.Speed : null,
            Timestamp = DateTimeOffset.FromUnixTimeMilliseconds(location.Time)
        });

    }

    public void OnProviderDisabled(string provider)
    {
        Debug.WriteLine("Android Track Location Listener Disabled");
    }

    public void OnProviderEnabled(string provider)
    {
        Debug.WriteLine("Android Track Location Listener Enabled");
    }

    public void OnStatusChanged(string provider, [GeneratedEnum] Availability status, Bundle extras)
    {
        Debug.WriteLine("Android Track Location Status Changed：" + status.ToString());
    }
}

public class GnssStatusCallback : GnssStatus.Callback
{
    public GnssStatusCallback(TrackService trackService)
    {
        TrackService = trackService;
    }

    public TrackService TrackService { get; }

    public override void OnSatelliteStatusChanged(GnssStatus status)
    {
        base.OnSatelliteStatusChanged(status);
        TrackService.GnssStatus = new GnssStatusInfo()
        {
            Total = status.SatelliteCount,
            Fixed = Enumerable
                .Range(0, status.SatelliteCount)
                .Where(status.UsedInFix)
                .Count()
        };
    }
}
