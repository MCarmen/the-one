/*
 * Released under GPLv3. See LICENSE.txt for details.
 */
package interfaces;

import core.NetworkInterface;
import core.Settings;

/**
 * A broadcast interface for links between nodes in different orbits (e.g.,
 * optical links between LEO and GEO satellites). Works like
 * {@link SimpleBroadcastInterface}, but the nodes must have a minimum
 * altitude difference to connect (so that, e.g., two LEO or two GEO
 * satellites do not connect). With the default settings it behaves exactly
 * like {@link SimpleBroadcastInterface}.
 */
public class InterOrbitInterface extends SimpleBroadcastInterface {
	/** minimum altitude difference (km) between the nodes for them to
	 * connect -setting id ({@value}). Default = 0 */
	public static final String MIN_ALTITUDE_DIFF_S = "minAltitudeDifference";

	private double minAltitudeDifference;

	/**
	 * Reads the interface settings from the Settings file
	 * @param s The settings object
	 */
	public InterOrbitInterface(Settings s) {
		super(s);
		this.minAltitudeDifference = s.getDouble(MIN_ALTITUDE_DIFF_S, 0);
		ensurePositiveValue(this.minAltitudeDifference, MIN_ALTITUDE_DIFF_S);
	}

	/**
	 * Copy constructor
	 * @param ni the copied network interface object
	 */
	public InterOrbitInterface(InterOrbitInterface ni) {
		super(ni);
		this.minAltitudeDifference = ni.minAltitudeDifference;
	}

	@Override
	public NetworkInterface replicate() {
		return new InterOrbitInterface(this);
	}

	/**
	 * Returns the minimum altitude difference between the nodes for them to
	 * connect
	 * @return The minimum altitude difference (km)
	 */
	public double getMinAltitudeDifference() {
		return this.minAltitudeDifference;
	}

	/**
	 * Returns true if another interface is within range of this interface and
	 * the altitude difference between both hosts is at least the minimum one
	 * @param anotherInterface The another interface
	 * @return True if the interface is within range, false if not
	 */
	@Override
	protected boolean isWithinRange(NetworkInterface anotherInterface) {
		double altDiff = Math.abs(this.host.getAltitude() -
				anotherInterface.getHost().getAltitude());
		if (altDiff < this.minAltitudeDifference) {
			return false;
		}
		return super.isWithinRange(anotherInterface);
	}

}
