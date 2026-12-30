using System;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using Windows.Foundation;
using Windows.UI.Notifications;
using Windows.UI.Notifications.Management;

/// <summary>
/// Guarded registration/release probe for a future authorised packaged run.
/// With no arguments it exits before touching any Windows notification API.
/// It never requests permission, enumerates history or reads notification
/// identifiers, applications or content.
/// </summary>
public static class NotificationRegistrationProbe
{
    private const int ErrorInsufficientBuffer = 122;
    private const int AppModelErrorNoPackage = 15700;

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = false)]
    private static extern int GetCurrentPackageFullName(
        ref int packageFullNameLength, StringBuilder packageFullName);

    private static bool HasPackageIdentity()
    {
        int length = 0;
        int result = GetCurrentPackageFullName(ref length, null);
        if (result == AppModelErrorNoPackage)
        {
            return false;
        }
        if (result == ErrorInsufficientBuffer && length > 0)
        {
            StringBuilder name = new StringBuilder(length);
            return GetCurrentPackageFullName(ref length, name) == 0;
        }
        return false;
    }

    private static string Hex(int value)
    {
        return "0x" + value.ToString("X8");
    }

    [MTAThread]
    public static int Main(string[] args)
    {
        int seconds;
        if (args == null || args.Length != 3 || args[0] != "--authorized"
            || args[1] != "--seconds" || !int.TryParse(args[2], out seconds)
            || seconds < 1 || seconds > 30)
        {
            Console.WriteLine(
                "REGISTRATION_PROBE_REFUSED reason=EXPLICIT_AUTHORIZED_ARGUMENTS_REQUIRED");
            return 2;
        }

        // Gate before constructing a listener. This only asks whether this
        // process has package identity; it does not inspect package contents.
        if (!HasPackageIdentity())
        {
            Console.WriteLine("REGISTRATION_PROBE_REFUSED reason=NO_PACKAGE_IDENTITY identity=NONE");
            return 3;
        }

        string stage = "current";
        UserNotificationListener listener = null;
        UserNotificationListenerAccessStatus accessBefore;
        try
        {
            Console.WriteLine(
                "REGISTRATION_PROBE_START identity=PRESENT requested=false seconds=" + seconds
                + " apartment=" + Thread.CurrentThread.GetApartmentState()
                + " windows=" + Environment.OSVersion.Version);
            listener = UserNotificationListener.Current;
            stage = "access";
            accessBefore = listener.GetAccessStatus();
            if (accessBefore != UserNotificationListenerAccessStatus.Allowed)
            {
                Console.WriteLine(
                    "REGISTRATION_PROBE_NOT_AUTHORIZED access=" + accessBefore
                    + " requested=false");
                return 4;
            }
        }
        catch (Exception error)
        {
            Exception cause = error.GetBaseException();
            Console.WriteLine(
                "REGISTRATION_PROBE_FAILED stage=" + stage
                + " hresult=" + Hex(cause.HResult)
                + " exception=" + cause.GetType().Name);
            return 1;
        }

        int added = 0;
        int removed = 0;
        bool subscribed = false;
        bool failed = false;
        TypedEventHandler<UserNotificationListener, UserNotificationChangedEventArgs> handler =
            delegate(UserNotificationListener sender, UserNotificationChangedEventArgs change)
            {
                if (change == null)
                {
                    return;
                }
                if (change.ChangeKind == UserNotificationChangedKind.Added)
                {
                    Interlocked.Increment(ref added);
                }
                else if (change.ChangeKind == UserNotificationChangedKind.Removed)
                {
                    Interlocked.Increment(ref removed);
                }
            };

        try
        {
            stage = "register";
            listener.NotificationChanged += handler;
            subscribed = true;
            stage = "waiting";
            Thread.Sleep(seconds * 1000);
        }
        catch (Exception error)
        {
            Exception cause = error.GetBaseException();
            Console.WriteLine(
                "REGISTRATION_PROBE_FAILED stage=" + stage
                + " hresult=" + Hex(cause.HResult)
                + " exception=" + cause.GetType().Name);
            failed = true;
        }

        bool released = false;
        if (subscribed)
        {
            try
            {
                stage = "unregister";
                listener.NotificationChanged -= handler;
                released = true;
            }
            catch (Exception error)
            {
                Exception cause = error.GetBaseException();
                Console.WriteLine(
                    "REGISTRATION_PROBE_RELEASE_FAILED stage=" + stage
                    + " hresult=" + Hex(cause.HResult)
                    + " exception=" + cause.GetType().Name);
                failed = true;
            }
        }
        if (failed)
        {
            return 1;
        }

        UserNotificationListenerAccessStatus accessAfter;
        try
        {
            accessAfter = listener.GetAccessStatus();
        }
        catch (Exception error)
        {
            Exception cause = error.GetBaseException();
            Console.WriteLine(
                "REGISTRATION_PROBE_FAILED stage=recheck"
                + " hresult=" + Hex(cause.HResult)
                + " exception=" + cause.GetType().Name);
            return 1;
        }
        if (accessAfter != UserNotificationListenerAccessStatus.Allowed)
        {
            Console.WriteLine(
                "REGISTRATION_PROBE_ACCESS_CHANGED accessBefore=" + accessBefore
                + " accessAfter=" + accessAfter
                + " released=" + released.ToString().ToLowerInvariant());
            return 5;
        }

        Console.WriteLine(
            "REGISTRATION_PROBE_OK identity=PRESENT accessBefore=" + accessBefore
            + " accessAfter=" + accessAfter
            + " registered=true released=" + released.ToString().ToLowerInvariant()
            + " added=" + added + " removed=" + removed + " seconds=" + seconds);
        return 0;
    }
}
