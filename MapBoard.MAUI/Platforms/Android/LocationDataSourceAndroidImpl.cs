using Android.Content;
using Android.Hardware;
using Android.Locations;
using Android.OS;
using Android.Runtime;
using CommunityToolkit.Maui.Alerts;
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Location;
using MapBoard.Presentation.Services;
using MapBoard.Views;
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Text;
using System.Threading.Tasks;
using Debug = System.Diagnostics.Debug;
using Trace = System.Diagnostics.Trace;

namespace MapBoard.Platforms.Android
{
    public class LocationDataSourceAndroidImpl : LocationDataSource
    {
        public enum LocationProvider
        {
            None,
            Gps,
            Network,
            Fused,
            Others
        }

        private LocationDisplayLocationListener locationListener;
        private LocationDisplaySensorListener sensorListener;
        private LocationDisplayGnssListener gnssListener;

        private LocationManager locationManager;
        private SensorManager sensorManager;

        public LocationProvider LastLocationProvider { get; private set; } = LocationProvider.None;
        private global::Android.Locations.Location lastNotFixedGpxLocation = null;
        private DateTime lastGpsTime = DateTime.MinValue;

        private bool isListening = false;

        /// <summary>
        /// GNSS 状态回调是否注册成功。注册失败时拿不到“是否已定位”，GPS 点要直接上屏，不能永久缓存。
        /// </summary>
        private bool gnssStatusAvailable = true;
        public LocationDataSourceAndroidImpl()
        {
            Debug.WriteLine("Create new LocationDataSourceAndroidImpl");


            locationManager = Platform.AppContext.GetSystemService(Context.LocationService) as LocationManager;
            sensorManager = Platform.AppContext.GetSystemService(Context.SensorService) as SensorManager;

        }

        private void GnssListener_IsFixedChanged(object sender, LocationDisplayGnssListener.IsGnssFixedChangedEventArgs e)
        {
            //当卫星锁定时，有时候GNSS的回调会比位置监听的通知来得晚
            //因此就需要在GNSS收到回调时去判断一下是不是最近GPS已经报告过位置
            DateTime now = DateTime.Now;
            if (e.IsFixed
                && (now - lastGpsTime).TotalSeconds < 3 //如果GPS位置在一秒内已经更新
                && lastNotFixedGpxLocation != null)
            {
                UpdateLocation(lastNotFixedGpxLocation);
                lastNotFixedGpxLocation = null;
            }
        }

        private void SensorListener_AzimuthCanged(object sender, LocationDisplaySensorListener.AzimuthCangedEventArgs e)
        {
            UpdateHeading(e.Azimuth);
        }
        private void LocationListener_LocationChanged(object sender, LocationChangedEventArgs e)
        {
            var location = e.Location;
            Debug.WriteLine($"Provider: {location.Provider}; Is fixed: {gnssListener.IsFixed}");
            switch (location.Provider)
            {
                case LocationManager.GpsProvider when gnssStatusAvailable && gnssListener.IsFixed:
                    //来自GPS并且GPS已经定位，更新位置
                    UpdateLocation(location);
                    break;
                case LocationManager.GpsProvider when gnssStatusAvailable && !gnssListener.IsFixed:
                    //来自GPS并且但GPS还未定位，保留
                    lastNotFixedGpxLocation = location;
                    lastGpsTime = DateTime.Now;
                    break;
                case LocationManager.GpsProvider:
                    //拿不到 GNSS 状态（注册失败）时无法判断是否定位，直接上屏，避免 GPS 点被永久缓存
                    UpdateLocation(location);
                    break;
                case LocationManager.FusedProvider
                or LocationManager.NetworkProvider
                when !gnssStatusAvailable || !gnssListener.IsFixed:
                    //来自融合或网络并且GPS没有定位，更新位置
                    UpdateLocation(location);
                    break;
                default:
                    //来自融合但GPS已经定位，忽略
                    break;
            }
        }

        private void UpdateLocation(global::Android.Locations.Location location)
        {
            UpdateLocation(new Esri.ArcGISRuntime.Location.Location(
                location.HasAltitude ?
                    new MapPoint(location.Longitude, location.Latitude, location.Altitude, SpatialReferences.Wgs84)
                    : new MapPoint(location.Longitude, location.Latitude, SpatialReferences.Wgs84),
                location.HasAccuracy ? location.Accuracy : double.NaN,
                location.HasSpeed ? location.Speed : 0,
                location.HasBearing ? location.Bearing : double.NaN,
                false
                ));
            LastLocationProvider = location.Provider switch
            {
                LocationManager.FusedProvider => LocationProvider.Fused,
                LocationManager.GpsProvider => LocationProvider.Gps,
                LocationManager.NetworkProvider => LocationProvider.Network,
                _ => LocationProvider.Others,
            };
        }

        protected override async Task OnStartAsync()
        {
            if (isListening)
            {
                Debug.WriteLine("DataSource abort startting");
                return;
            }
            Debug.WriteLine("DataSource startting");
            await MainThread.InvokeOnMainThreadAsync(() =>
            {
                locationListener = new LocationDisplayLocationListener();
                locationListener.LocationChanged += LocationListener_LocationChanged;

                sensorListener = new LocationDisplaySensorListener();
                sensorListener.AzimuthCanged += SensorListener_AzimuthCanged;

                gnssListener = new LocationDisplayGnssListener();
                gnssListener.IsFixedChanged += GnssListener_IsFixedChanged;

                //感觉是MAUI的关系，多次关闭打开后，再关闭，就会一直挂着位置服务。仅GpsProvider。
                //貌似每次重新new上面的对象以后，可以解决这个问题
                try
                {
                    // 不能只挑“存在且已启用”的 provider 再抛错：定位总开关关闭时 enabled 为空，
                    // 但 Android 允许对已禁用的 provider 注册请求，用户打开定位后会自动恢复上报。
                    // 因此逐个直接请求，只有“provider 不存在”才抛 IllegalArgumentException，跳过即可。
                    bool requested = TryRequestLocationUpdates(LocationManager.GpsProvider, locationListener);
                    requested |= TryRequestLocationUpdates(LocationManager.FusedProvider, locationListener);
                    if (!requested)
                    {
                        requested = TryRequestLocationUpdates(LocationManager.NetworkProvider, locationListener);
                    }

                    if (!requested)
                    {
                        isListening = false;
                        Debug.WriteLine("没有可注册的定位提供者");
                        Toast.Make("无法获取位置信息，请检查定位服务是否已开启").Show();
                        return;
                    }

                    try
                    {
                        locationManager.RegisterGnssStatusCallback(gnssListener, null);
                        gnssStatusAvailable = true;
                    }
                    catch (Exception ex)
                    {
                        // 只有粗略定位权限、或设备没有 GNSS 时注册会失败；没有 GNSS 状态不能阻塞 GPS 点上屏
                        gnssStatusAvailable = false;
                        Debug.WriteLine("注册 GNSS 状态回调失败：" + ex.Message);
                    }

                    sensorManager.RegisterListener(sensorListener,
                        sensorManager.GetDefaultSensor(SensorType.Accelerometer),
                        SensorDelay.Ui);
                    sensorManager.RegisterListener(sensorListener,
                        sensorManager.GetDefaultSensor(SensorType.MagneticField),
                        SensorDelay.Ui);

                    isListening = true;
                }
                catch (Exception ex)
                {
                    isListening = false;
                    Debug.WriteLine("启动定位数据源失败：" + ex.Message);
                    Toast.Make("无法获取位置信息，请检查定位权限后重试").Show();
                }
            });
            Debug.WriteLine("DataSource started");
        }

        /// <summary>
        /// 尝试向一个 provider 注册定位监听；provider 不存在时 Android 会抛异常，这里吞掉并返回 false。
        /// </summary>
        private bool TryRequestLocationUpdates(string provider, ILocationListener listener)
        {
            try
            {
                IMobileSettingsService mobileSettings = MapBoard.Services.CompositionRoot.Get<IMobileSettingsService>();
                locationManager.RequestLocationUpdates(provider,
                    mobileSettings.TrackMinTimeSpan * 1000,
                    mobileSettings.TrackMinDistance,
                    listener);
                return true;
            }
            catch (Exception ex)
            {
                Debug.WriteLine($"请求定位提供者 {provider} 失败：{ex.Message}");
                return false;
            }
        }

        protected override Task OnStopAsync()
        {
            Debug.WriteLine("DataSource stopping");
            isListening = false;

            try
            {
                locationManager.RemoveUpdates(locationListener);
            }
            catch (Exception ex)
            {
                Debug.WriteLine("停止定位监听失败：" + ex.Message);
            }

            try
            {
                locationManager.UnregisterGnssStatusCallback(gnssListener);
            }
            catch (Exception ex)
            {
                // GNSS 回调本来就没注册成功时，这里可能抛“未注册”的异常
                Debug.WriteLine("注销 GNSS 状态回调失败：" + ex.Message);
            }

            sensorManager.UnregisterListener(sensorListener);
            gnssStatusAvailable = true;

            locationListener.LocationChanged -= LocationListener_LocationChanged;
            sensorListener.AzimuthCanged -= SensorListener_AzimuthCanged;
            gnssListener.IsFixedChanged -= GnssListener_IsFixedChanged;

            locationListener = null;
            sensorListener = null;
            gnssListener = null;
            Debug.WriteLine("DataSource stopped");
            return Task.CompletedTask;
        }
    }

    public class LocationDisplayGnssListener : GnssStatus.Callback
    {
        private bool isFixed;

        public bool IsFixed
        {
            get => isFixed;
            private set
            {
                if (isFixed != value)
                {
                    IsFixedChanged?.Invoke(this, new IsGnssFixedChangedEventArgs(value));
                }
                isFixed = value;
            }
        }

        public event EventHandler<IsGnssFixedChangedEventArgs> IsFixedChanged;

        public override void OnSatelliteStatusChanged(GnssStatus status)
        {
            base.OnSatelliteStatusChanged(status);
            Debug.WriteLine($"Satellite Status Changed: {Enumerable.Range(0, status.SatelliteCount).Where(status.UsedInFix).Count()}/{status.SatelliteCount}");

            int fixedSatellitesCount = 0;
            int satelliteCount = status.SatelliteCount;

            for (int i = 0; i < satelliteCount; i++)
            {
                if (status.UsedInFix(i))
                {
                    fixedSatellitesCount++;
                    if (fixedSatellitesCount >= 4)
                    {
                        IsFixed = true;
                        return;
                    }
                }
            }
            IsFixed = false;
        }

        public class IsGnssFixedChangedEventArgs(bool isFixed) : EventArgs
        {
            public bool IsFixed { get; } = isFixed;
        }
    }

    public class LocationDisplayLocationListener : Java.Lang.Object, ILocationListener
    {
        public event EventHandler<LocationChangedEventArgs> LocationChanged;
        public void OnLocationChanged(global::Android.Locations.Location location)
        {
            LocationChanged?.Invoke(this, new LocationChangedEventArgs(location));
        }

        public void OnProviderDisabled(string provider)
        {
            Debug.WriteLine("Android Location Listener Disabled");
        }

        public void OnProviderEnabled(string provider)
        {
            Debug.WriteLine("Android Location Listener Enabled");
        }

        public void OnStatusChanged(string provider, [GeneratedEnum] Availability status, Bundle extras)
        {
            Debug.WriteLine("Android Location Status Changed：" + status.ToString());
        }

    }

    public class LocationDisplaySensorListener : Java.Lang.Object, ISensorEventListener
    {
        public event EventHandler<AzimuthCangedEventArgs> AzimuthCanged;
        private float[] gravity;
        private float[] magnetic;

        public void OnAccuracyChanged(Sensor sensor, [GeneratedEnum] SensorStatus accuracy)
        {
        }

        public void OnSensorChanged(SensorEvent e)
        {
            if (e.Sensor.Type == SensorType.Accelerometer)
            {
                gravity = [.. e.Values];
            }
            else if (e.Sensor.Type == SensorType.MagneticField)
            {
                magnetic = [.. e.Values];
            }
            if (gravity != null && magnetic != null)
            {
                float[] R = new float[9];
                float[] I = new float[9];
                bool success = SensorManager.GetRotationMatrix(R, I, gravity, magnetic);
                if (success)
                {
                    float[] orientation = new float[3];
                    SensorManager.GetOrientation(R, orientation);
                    var azimuth = (orientation[0] * (180 / Math.PI) + 360) % 360;
                    AzimuthCanged?.Invoke(this, new AzimuthCangedEventArgs(azimuth));
                }
            }
        }

        public class AzimuthCangedEventArgs(double azimuth) : EventArgs
        {
            public double Azimuth { get; } = azimuth;
        }
    }
}
