// Windows process loopback. This helper never opens a microphone or the system mix.
using System;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;

namespace Jello {
    [ComImport, Guid("72A22D78-CDE4-431D-B8CC-843A71199B6D"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IActivation {
        [PreserveSig] int GetActivateResult(out int result, [MarshalAs(UnmanagedType.IUnknown)] out object audio);
    }
    [ComVisible(true), Guid("94ea2b94-e9cc-49e0-c0ff-ee64ca8f5b90"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IAgileObject {}
    [ComVisible(true), Guid("41D949AB-9862-444A-80F6-C261334DA5EB"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface ICompletion {
        [PreserveSig] int ActivateCompleted(IActivation operation);
    }
    [ComImport, Guid("1CB9AD4C-DBFA-4c32-B178-C2F568A703B2"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IAudioClient {
        [PreserveSig] int Initialize(int share, uint flags, long duration, long period, IntPtr format, IntPtr session);
        void GetBufferSize(); void GetStreamLatency(); void GetCurrentPadding();
        void IsFormatSupported(); void GetMixFormat(); void GetDevicePeriod();
        [PreserveSig] int Start();
        [PreserveSig] int Stop();
        void Reset(); void SetEventHandle();
        [PreserveSig] int GetService(ref Guid id, [MarshalAs(UnmanagedType.IUnknown)] out object service);
    }
    [ComImport, Guid("C8ADBD64-E71E-48A0-A4DE-185C395CD317"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface ICapture {
        [PreserveSig] int GetBuffer(out IntPtr data, out uint frames, out uint flags, IntPtr position, IntPtr stamp);
        [PreserveSig] int ReleaseBuffer(uint frames);
        [PreserveSig] int GetNextPacketSize(out uint frames);
    }
    [ComVisible(true), ClassInterface(ClassInterfaceType.None)]
    public sealed class SpotifyLoopback : ICompletion, IAgileObject {
        [DllImport("Mmdevapi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
        static extern int ActivateAudioInterfaceAsync(string device, ref Guid id, IntPtr parameters,
            ICompletion callback, out IActivation operation);
        readonly ManualResetEvent ready = new ManualResetEvent(false);
        object audio;
        int result;
        public int ActivateCompleted(IActivation operation) {
            try {
                int hr = operation.GetActivateResult(out result, out audio);
                if (hr < 0) result = hr;
            } catch (Exception ex) { result = Marshal.GetHRForException(ex); }
            finally { ready.Set(); }
            return 0;
        }
        static void Check(int hr) { if (hr < 0) Marshal.ThrowExceptionForHR(hr); }
        IAudioClient Activate(int pid) {
            // VT_BLOB containing AUDIOCLIENT_ACTIVATION_PARAMS with INCLUDE_TARGET_PROCESS_TREE.
            IntPtr args = Marshal.AllocCoTaskMem(40);
            try {
                Marshal.Copy(new byte[40], 0, args, 40);
                Marshal.WriteInt16(args, 65);
                Marshal.WriteInt32(args, 8, 12);
                Marshal.WriteIntPtr(args, IntPtr.Size == 8 ? 16 : 12, IntPtr.Add(args,24));
                Marshal.WriteInt32(args, 24, 1);
                Marshal.WriteInt32(args, 28, pid);
                Guid id = typeof(IAudioClient).GUID;
                IActivation operation;
                Check(ActivateAudioInterfaceAsync(@"VAD\Process_Loopback", ref id, args, this, out operation));
                if (!ready.WaitOne(4000)) throw new TimeoutException();
                GC.KeepAlive(operation);
                Check(result);
                return (IAudioClient)audio;
            } finally { Marshal.FreeCoTaskMem(args); }
        }
        public static void Run(int maxPackets, int parentId) {
            var parent = Process.GetProcessById(parentId);
            int session = Process.GetCurrentProcess().SessionId;
            // The desktop application owns the earliest process. Child audio renderers are included.
            Process spotify = null;
            foreach (var p in Process.GetProcessesByName("Spotify")) {
                if (p.SessionId != session) continue;
                if (spotify == null || p.StartTime < spotify.StartTime) spotify = p;
            }
            if (spotify == null) return;
            var client = new SpotifyLoopback().Activate(spotify.Id);
            IntPtr fmt = Marshal.AllocCoTaskMem(18);
            try {
                // Stereo signed PCM, 48 kHz. Process loopback has no GetMixFormat.
                Marshal.Copy(new byte[]{1,0,2,0,128,187,0,0,0,238,2,0,4,0,16,0,0,0}, 0, fmt, 18);
                Check(client.Initialize(0, 0x80020000u, 1000000, 0, fmt, IntPtr.Zero));
            } finally { Marshal.FreeCoTaskMem(fmt); }
            object service;
            Guid captureId = typeof(ICapture).GUID;
            Check(client.GetService(ref captureId, out service));
            ICapture capture = (ICapture)service;
            var output = Console.OpenStandardOutput();
            byte[] buffer = new byte[192000];
            Check(client.Start());
            try {
                int empty = 0;
                while (!parent.HasExited && !spotify.HasExited && maxPackets != 0) {
                    uint frames;
                    Check(capture.GetNextPacketSize(out frames));
                    if (frames == 0) { if (++empty > 1500) break; Thread.Sleep(6); continue; }
                    empty = 0;
                    IntPtr data;
                    uint flags;
                    Check(capture.GetBuffer(out data, out frames, out flags, IntPtr.Zero, IntPtr.Zero));
                    int count = checked((int)frames * 4);
                    try {
                        if ((flags & 2) != 0) Array.Clear(buffer, 0, count);
                        else Marshal.Copy(data, buffer, 0, count);
                    } finally { Check(capture.ReleaseBuffer(frames)); }
                    output.Write(buffer, 0, count);
                    if (maxPackets > 0) maxPackets--;
                }
            } finally { client.Stop(); }
        }
    }
}
