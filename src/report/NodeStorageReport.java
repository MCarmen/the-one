/*
 * Released under GPLv3. See LICENSE.txt for details.
 */
package report;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import core.DTNHost;
import core.Message;
import core.MessageListener;
import core.Settings;
import core.UpdateListener;

/**
 * Reports, for each node that generates messages, how much data it generated,
 * lost because it did not fit in its buffer and got delivered, the delivery
 * latency, and the occupancy of its buffer. A message counts as lost if it is
 * dropped by its source node at the moment it is created (see the setting
 * {@link routing.ActiveRouter#REJECT_WHEN_FULL_S}). Pending data are the data
 * generated that were neither lost nor delivered. Sizes are in MB.
 * A message is delivered only once: when copies of it reach several final
 * recipients (e.g. several nodes of an anycast group), only the first one
 * counts, and the others are reported as repeated deliveries in the last
 * line ("total") of the report.
 */
public class NodeStorageReport extends Report
		implements MessageListener, UpdateListener {
	/** How often (seconds) the buffers are sampled -setting id ({@value}) */
	public static final String OCCUPANCY_INTERVAL_S = "occupancyInterval";
	/** A node is congested when the occupancy (%) of its buffer is at least
	 * this value -setting id ({@value}) */
	public static final String CONGESTION_OCCUPANCY_S = "congestionOccupancy";
	/** Write also the occupancy of each node in each sample, as lines
	 * "time node occupancy" -setting id ({@value}). Boolean valued. */
	public static final String OCCUPANCY_SERIES_S = "occupancySeries";

	/** Default value for the sampling interval */
	public static final int DEF_OCCUPANCY_INTERVAL = 10;
	/** Default value for the congestion occupancy */
	public static final double DEF_CONGESTION_OCCUPANCY = 95;

	private static final double BYTES_IN_MB = 1000000.0;

	private int interval;
	private double congestionOccupancy;
	private boolean occupancySeries;
	private double lastSample;
	private Map<DTNHost, NodeStats> stats;
	/** IDs of the messages already delivered to some final recipient */
	private Set<String> deliveredIds;
	/** Copies that reached another final recipient after the first one */
	private int repeatedDeliveries;

	/**
	 * Constructor.
	 */
	public NodeStorageReport() {
		init();
	}

	@Override
	protected void init() {
		super.init();
		Settings s = getSettings();
		this.interval = s.getInt(OCCUPANCY_INTERVAL_S, DEF_OCCUPANCY_INTERVAL);
		this.congestionOccupancy = s.getDouble(CONGESTION_OCCUPANCY_S,
				DEF_CONGESTION_OCCUPANCY);
		this.occupancySeries = s.getBoolean(OCCUPANCY_SERIES_S, false);
		this.lastSample = Double.NEGATIVE_INFINITY;
		this.stats = new TreeMap<DTNHost, NodeStats>();
		this.deliveredIds = new HashSet<String>();
		this.repeatedDeliveries = 0;

		if (this.occupancySeries) {
			write("# time node occupancy");
		}
	}

	private NodeStats getStats(DTNHost host) {
		NodeStats s = this.stats.get(host);
		if (s == null) {
			s = new NodeStats();
			this.stats.put(host, s);
		}
		return s;
	}

	public void newMessage(Message m) {
		if (isWarmup()) {
			addWarmupID(m.getId());
			return;
		}

		NodeStats s = getStats(m.getFrom());
		s.generated++;
		s.generatedBytes += m.getSize();
	}

	public void messageDeleted(Message m, DTNHost where, boolean dropped) {
		if (isWarmupID(m.getId())) {
			return;
		}

		if (dropped && where == m.getFrom() &&
				m.getCreationTime() == getSimTime()) {
			NodeStats s = getStats(where);
			s.lost++;
			s.lostBytes += m.getSize();
		}
	}

	public void messageTransferred(Message m, DTNHost from, DTNHost to,
			boolean firstDelivery) {
		if (!firstDelivery || isWarmupID(m.getId())) {
			return;
		}
		if (!this.deliveredIds.add(m.getId())) {
			/* a copy already reached another final recipient */
			this.repeatedDeliveries++;
			return;
		}

		NodeStats s = getStats(m.getFrom());
		double latency = getSimTime() - m.getCreationTime();
		s.delivered++;
		s.deliveredBytes += m.getSize();
		s.latencySum += latency;
		s.maxLatency = Math.max(s.maxLatency, latency);
	}

	public void messageTransferStarted(Message m, DTNHost from, DTNHost to) { }

	public void messageTransferAborted(Message m, DTNHost from, DTNHost to) { }

	public void updated(List<DTNHost> hosts) {
		if (isWarmup() || getSimTime() - this.lastSample < this.interval) {
			return;
		}
		this.lastSample = getSimTime();

		for (DTNHost host : hosts) {
			double occupancy = Math.min(host.getBufferOccupancy(), 100.0);
			NodeStats s = getStats(host);
			s.samples++;
			s.occupancySum += occupancy;
			s.maxOccupancy = Math.max(s.maxOccupancy, occupancy);
			if (occupancy >= this.congestionOccupancy) {
				s.congestedSamples++;
			}
			if (this.occupancySeries && !host.isGroundNode()) {
				write(format(getSimTime()) + " " + host + " " +
						format(occupancy));
			}
		}
	}

	@Override
	public void done() {
		write("# node generated_msgs generated_MB lost_msgs lost_MB " +
				"delivered_msgs delivered_MB pending_MB avg_latency_s " +
				"max_latency_s avg_occupancy_% max_occupancy_% " +
				"congested_s congested_%");

		int generated = 0, lost = 0, delivered = 0;
		long generatedBytes = 0, lostBytes = 0, deliveredBytes = 0;
		for (Map.Entry<DTNHost, NodeStats> e : this.stats.entrySet()) {
			NodeStats s = e.getValue();
			if (s.generated > 0) {
				write(e.getKey() + " " + s.toLine());
				generated += s.generated;
				lost += s.lost;
				delivered += s.delivered;
				generatedBytes += s.generatedBytes;
				lostBytes += s.lostBytes;
				deliveredBytes += s.deliveredBytes;
			}
		}

		write("# total generated_msgs generated_MB lost_msgs lost_MB " +
				"delivered_msgs delivered_MB delivered_% repeated_deliveries");
		write("total " + generated + " " +
				format(generatedBytes / BYTES_IN_MB) + " " + lost + " " +
				format(lostBytes / BYTES_IN_MB) + " " + delivered + " " +
				format(deliveredBytes / BYTES_IN_MB) + " " +
				format(generated > 0 ? 100.0 * delivered / generated : 0) +
				" " + this.repeatedDeliveries);
		super.done();
	}

	/**
	 * The values measured for a node
	 */
	private class NodeStats {
		private int generated;
		private int lost;
		private int delivered;
		private long generatedBytes;
		private long lostBytes;
		private long deliveredBytes;
		private double latencySum;
		private double maxLatency;
		private int samples;
		private int congestedSamples;
		private double occupancySum;
		private double maxOccupancy;

		private String toLine() {
			long pendingBytes = generatedBytes - lostBytes - deliveredBytes;

			return generated + " " + format(generatedBytes / BYTES_IN_MB) +
				" " + lost + " " + format(lostBytes / BYTES_IN_MB) +
				" " + delivered + " " + format(deliveredBytes / BYTES_IN_MB) +
				" " + format(pendingBytes / BYTES_IN_MB) +
				" " + format(delivered > 0 ? latencySum / delivered : 0) +
				" " + format(maxLatency) +
				" " + format(samples > 0 ? occupancySum / samples : 0) +
				" " + format(maxOccupancy) +
				" " + format(congestedSamples * (double)interval) +
				" " + format(samples > 0 ?
						100.0 * congestedSamples / samples : 0);
		}
	}

}
