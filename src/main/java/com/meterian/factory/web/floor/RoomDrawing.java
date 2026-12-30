package com.meterian.factory.web.floor;

/** Draws the scene of a room as inline SVG. floor.css gives the colors to the classes. */
final class RoomDrawing {

    private static final String DOCK = """
            <rect class="line paint-cream" x="20" y="20" width="180" height="150"/>\
            <path class="line" d="M20 50h180M20 80h180"/>\
            <rect class="line paint-wood" x="42" y="122" width="52" height="48"/>\
            <rect class="line paint-dark-wood" x="98" y="104" width="72" height="66"/>\
            <path class="line" d="M134 104v22M68 122v14"/>""";
    private static final String WORKSHOP = """
            <path class="line" d="M0 170h330"/>\
            <path class="line paint-peach" d="M40 70V34h40v36M106 70V48h30v22"/>\
            <rect class="line paint-machine" x="16" y="70" width="170" height="100" rx="8"/>\
            <rect class="line paint-peach" x="36" y="94" width="62" height="40" rx="5"/>\
            <path class="line" d="M50 122l14-16"/>\
            <circle class="line paint-yellow" cx="130" cy="106" r="8"/>\
            <circle class="line paint-green" cx="158" cy="106" r="8"/>\
            <circle class="teeth" cx="256" cy="116" r="42"/>\
            <circle class="line paint-peach" cx="256" cy="116" r="39"/>\
            <circle class="paint-ink" cx="256" cy="116" r="11"/>""";
    private static final String INSPECTION = """
            <rect class="line paint-sky" x="14" y="18" width="270" height="152" rx="6"/>\
            <path class="paint-hill" d="M17 124q43-34 87-6t80-14 97 6v57H17z"/>\
            <circle class="paint-cream" cx="224" cy="56" r="19"/>\
            <path class="line" d="M104 18v152M194 18v152M14 94h270"/>""";
    private static final String TRUCK = """
            <path class="line paint-cream" d="M14 170V40h132v130z"/>\
            <path class="line paint-red" d="M146 92h42l26 34v44h-68z"/>\
            <path class="line paint-sky" d="M160 104h22l14 20h-36z"/>\
            <circle class="line paint-steel" cx="50" cy="170" r="17"/>\
            <circle class="line paint-steel" cx="178" cy="170" r="17"/>\
            <path class="line" d="M58 102l16 16 30-34"/>""";
    private static final String BENCH = """
            <path class="line paint-wood" d="M14 100h192v16H14z"/>\
            <path class="line" d="M34 116v54M186 116v54M34 146h152"/>\
            <rect class="line paint-steel" x="40" y="62" width="58" height="38" rx="5"/>\
            <path class="line paint-yellow" d="M134 100l10-44h26l10 44z"/>\
            <path class="line" d="M157 56V36"/>""";

    private RoomDrawing() {
    }

    static String render(RoomKind kind) {
        return switch (kind) {
            case DOCK -> draw(220, DOCK);
            case WORKSHOP -> draw(330, WORKSHOP);
            case INSPECTION -> draw(300, INSPECTION);
            case SHIPPING -> draw(220, TRUCK);
            case OTHER -> draw(220, BENCH);
        };
    }

    private static String draw(int width, String shapes) {
        return "<svg class=\"floor-drawing\" viewBox=\"0 0 " + width + " 190\" aria-hidden=\"true\">" + shapes
                + "</svg>";
    }
}
