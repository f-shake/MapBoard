using Android.Content;
using Android.OS;
using MapBoard.IO;
using MapBoard.Platforms.Android;
using MapBoard.Presentation.Services;
using MapBoard.Services;
using Microsoft.Extensions.DependencyInjection;

namespace MapBoard
{
    public class AndroidServiceConnection : Java.Lang.Object, IServiceConnection
    {
        public void OnServiceConnected(ComponentName name, IBinder service)
        {
            AndroidTrackServiceBinder binder = (AndroidTrackServiceBinder)service;
            AndroidTrackService androidService = binder.Service;
            IServiceProvider services = CompositionRoot.Container;
            TrackServiceAdapter adapter = services.GetRequiredService<TrackServiceAdapter>();

            if (androidService.TrackService != null)
            {
                //Activity 被杀后重新连上已经在记录的服务：把记录对象挂回门面即可
                adapter.Attach(androidService.TrackService);
            }
            else
            {
                TrackService trackService = new TrackServiceAndroidImpl(
                    Platform.AppContext,
                    services.GetRequiredService<IMapViewAccessor>(),
                    services.GetRequiredService<IMobileSettingsService>(),
                    services.GetRequiredService<IFolderPaths>());
                androidService.SetTrackServiceAndStart(trackService);
            }
        }

        public void OnServiceDisconnected(ComponentName name)
        {
        }
    }
}
