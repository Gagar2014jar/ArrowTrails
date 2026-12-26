package dev.arrowtrails;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record TrailPayload(List<Segment> segments) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<TrailPayload> TYPE =
			new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("arrowtrails", "trail"));

	public static final StreamCodec<FriendlyByteBuf, TrailPayload> CODEC = StreamCodec.of(
			(buf, payload) -> {
				buf.writeVarInt(payload.segments().size());
				for (Segment s : payload.segments()) {
					buf.writeDouble(s.x1());
					buf.writeDouble(s.y1());
					buf.writeDouble(s.z1());
					buf.writeDouble(s.x2());
					buf.writeDouble(s.y2());
					buf.writeDouble(s.z2());
				}
			},
			buf -> {
				int size = buf.readVarInt();
				List<Segment> list = new ArrayList<>();
				for (int i = 0; i < size; i++) {
					list.add(new Segment(buf.readDouble(), buf.readDouble(), buf.readDouble(),
							buf.readDouble(), buf.readDouble(), buf.readDouble()));
				}
				return new TrailPayload(list);
			});

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
