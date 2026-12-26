package su.xash.engine.util;

import android.content.Context;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Consumer;

// Streams both phone-camera tracked hands to the Xash3D engine over local UDP.
public final class HandTrackingBridge implements AutoCloseable {
	private static final int PORT = 27099;
	private final Context context;
	private HandTracker tracker;
	private DatagramSocket socket;
	private InetAddress loopback;
	private boolean running;

	public HandTrackingBridge(Context context) {
		this.context = context.getApplicationContext();
	}

	public synchronized void start(int displayRotation) {
		if (running)
			return;
		try {
			loopback = InetAddress.getByName("127.0.0.1");
			socket = new DatagramSocket();
		} catch (Exception ignored) {
		}
		running = true;
		tracker = new HandTracker(context, false, new Consumer<float[]>() {
			@Override
			public void accept(float[] hands) {
				send(hands);
			}
		}, new Consumer<String>() {
			@Override
			public void accept(String status) {
			}
		});
		tracker.start(displayRotation);
	}

	private void send(float[] hands) {
		try {
			if (socket == null || loopback == null)
				return;
			byte[] b = new byte[48];
			ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
			for (int i = 0; i < 12; i++)
				bb.putFloat(i < hands.length ? hands[i] : 0f);
			socket.send(new DatagramPacket(b, b.length, loopback, PORT));
		} catch (Exception ignored) {
		}
	}

	public synchronized void stop() {
		if (!running)
			return;
		running = false;
		if (tracker != null) {
			try {
				tracker.close();
			} catch (Throwable ignored) {
			}
			tracker = null;
		}
		if (socket != null) {
			try {
				socket.close();
			} catch (Throwable ignored) {
			}
			socket = null;
		}
	}

	@Override
	public void close() {
		stop();
	}
}
